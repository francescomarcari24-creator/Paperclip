package com.project.paperclip.rules

import android.content.Context
import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.project.paperclip.data.local.PaperclipDatabase
import com.project.paperclip.data.model.ArchiveItem
import com.project.paperclip.data.model.ArchiveItemWithDetails
import com.project.paperclip.data.model.ItemType
import com.project.paperclip.data.repository.ArchiveRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID

private val Context.rulesStore: DataStore<Preferences> by preferencesDataStore(name = "auto_rules")

/** What a rule looks at. */
enum class RuleCondition(val label: String) {
    LINK_CONTAINS("Il link contiene"),
    TEXT_CONTAINS("Titolo o testo contiene"),
    TYPE_IS("Il tipo è")
}

/** What a rule does. */
enum class RuleAction(val label: String) {
    MOVE_TO_FOLDER("Sposta nella cartella"),
    ADD_TAG("Aggiungi l'etichetta")
}

/**
 * "When [condition] [value], [action] [targetId]". [value] is text for the "contains"
 * conditions, an [ItemType] name for [RuleCondition.TYPE_IS]; [targetId] a folder or a tag.
 * Fields are nullable for Gson, which ignores Kotlin defaults.
 */
data class AutoRule(
    val id: String = UUID.randomUUID().toString(),
    val condition: RuleCondition?,
    val value: String?,
    val action: RuleAction?,
    val targetId: Long?
) {
    fun matches(item: ArchiveItem): Boolean {
        val needle = value?.trim().orEmpty()
        return when (condition) {
            RuleCondition.LINK_CONTAINS -> item.itemType == ItemType.LINK && needle.isNotEmpty() &&
                item.contentUrl?.contains(needle, ignoreCase = true) == true
            RuleCondition.TEXT_CONTAINS -> needle.isNotEmpty() &&
                (item.title.contains(needle, ignoreCase = true) || item.description?.contains(needle, ignoreCase = true) == true)
            RuleCondition.TYPE_IS -> item.itemType.name == needle
            null -> false
        }
    }
}

/**
 * Automatic rules, set in the settings: each new item that matches is moved to a folder or
 * tagged. "New" means created after the rules last ran, whoever created it (editor, share sheet,
 * watch, import, sync), so the engine follows Room's invalidation tracker like the widgets. A
 * folder is set only on items without one: a choice made by hand wins.
 */
object AutoRules {

    private val KEY_ENABLED = booleanPreferencesKey("enabled")
    private val KEY_RULES = stringPreferencesKey("rules")
    /** Highest item id already looked at: only items after it are new. */
    private val KEY_LAST_ID = longPreferencesKey("last_id")
    private val gson = Gson()
    private val listType = object : TypeToken<List<AutoRule>>() {}.type
    private val mutex = Mutex()
    private const val TAG = "AutoRules"

    fun enabledFlow(context: Context): Flow<Boolean> = context.rulesStore.data.map { it[KEY_ENABLED] ?: false }

    fun rulesFlow(context: Context): Flow<List<AutoRule>> = context.rulesStore.data.map { readRules(it) }

    private fun readRules(prefs: Preferences): List<AutoRule> =
        prefs[KEY_RULES]?.let { runCatching { gson.fromJson<List<AutoRule>>(it, listType) }.getOrNull() }.orEmpty()
            .filter { it.condition != null && it.action != null && it.targetId != null }

    suspend fun setEnabled(context: Context, enabled: Boolean) {
        context.rulesStore.edit { it[KEY_ENABLED] = enabled }
    }

    suspend fun saveRules(context: Context, rules: List<AutoRule>) {
        context.rulesStore.edit { it[KEY_RULES] = gson.toJson(rules) }
    }

    @OptIn(FlowPreview::class)
    fun observeChanges(context: Context, scope: CoroutineScope) {
        val appContext = context.applicationContext
        scope.launch {
            PaperclipDatabase.getDatabase(appContext).invalidationTracker
                .createFlow("archive_items")
                // An import writes many rows: look once they are all in
                .debounce(1_000)
                .collect {
                    try {
                        processNew(appContext)
                    } catch (e: Exception) {
                        Log.w(TAG, "Rules failed", e)
                    }
                }
        }
    }

    private suspend fun processNew(context: Context) = mutex.withLock {
        val prefs = context.rulesStore.data.first()
        val repository = ArchiveRepository(PaperclipDatabase.getDatabase(context))
        val all = repository.getAllItems()
        val maxId = all.maxOfOrNull { it.id } ?: 0L
        val lastId = prefs[KEY_LAST_ID]
        // First run, or off: nothing before now counts as new
        if (lastId != null && prefs[KEY_ENABLED] == true) {
            val rules = readRules(prefs)
            if (rules.isNotEmpty()) {
                all.filter { it.id > lastId && it.deletedAt == null }.forEach { apply(repository, it.id, rules) }
            }
        }
        if (lastId == null || maxId > lastId) context.rulesStore.edit { it[KEY_LAST_ID] = maxId }
    }

    /** "Applica ora": runs the rules on every item outside the trash. Returns how many changed. */
    suspend fun applyToAll(context: Context): Int = mutex.withLock {
        val rules = readRules(context.rulesStore.data.first())
        val repository = ArchiveRepository(PaperclipDatabase.getDatabase(context))
        repository.getAllItems().filter { it.deletedAt == null }.count { apply(repository, it.id, rules) }
    }

    /** Applies [rules] to one item; returns whether it changed. */
    private suspend fun apply(repository: ArchiveRepository, itemId: Long, rules: List<AutoRule>): Boolean {
        val details: ArchiveItemWithDetails = repository.getItemWithDetailsById(itemId) ?: return false
        var item = details.item
        val tagIds = details.tags.map { it.id }.toMutableSet()
        val existingFolders = repository.getAllFolderIds()
        val existingTags = repository.getAllTagIds()
        var changed = false
        for (rule in rules.filter { it.matches(item) }) {
            val target = rule.targetId ?: continue
            when (rule.action) {
                RuleAction.MOVE_TO_FOLDER -> if (item.folderId == null && target in existingFolders) {
                    item = item.copy(folderId = target)
                    changed = true
                }
                RuleAction.ADD_TAG -> if (target in existingTags && tagIds.add(target)) changed = true
                null -> Unit
            }
        }
        // updatedAt is left alone: a rule is not an edit, and each device applies its own
        if (changed) repository.saveItemWithTags(item, tagIds.toList())
        return changed
    }
}
