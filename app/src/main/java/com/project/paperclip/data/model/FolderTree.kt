package com.project.paperclip.data.model

import java.text.Collator
import java.util.Locale

/**
 * The folders as a tree, built from their [Folder.parentId]. A folder whose parent is missing
 * (deleted on another device, not in a backup) or that would close a loop counts as top level,
 * so every folder always shows up exactly once.
 */
class FolderTree(folders: List<Folder>) {

    /** A folder with its depth (0: top level), in display order. */
    data class Entry(val folder: Folder, val depth: Int)

    private val byId = folders.associateBy { it.id }
    private val children: Map<Long?, List<Folder>>

    /** Every folder depth-first, each list sorted by name: what the pickers show. */
    val entries: List<Entry>

    init {
        val rootParent = folders.associate { it.id to effectiveParent(it) }
        children = folders.groupBy { rootParent[it.id] }
            .mapValues { (_, list) -> list.sortedWith { a, b -> collator.compare(a.name, b.name) } }
        entries = buildList {
            fun visit(parent: Long?, depth: Int) {
                children[parent].orEmpty().forEach { folder ->
                    add(Entry(folder, depth))
                    visit(folder.id, depth + 1)
                }
            }
            visit(null, 0)
        }
    }

    /** [folderId] and every folder inside it, at any depth. */
    fun withDescendants(folderId: Long): Set<Long> = buildSet {
        fun visit(id: Long) {
            if (!add(id)) return
            children[id].orEmpty().forEach { visit(it.id) }
        }
        visit(folderId)
    }

    /** Names from the top level down to [folderId], e.g. ["Lavoro", "Progetti"]. */
    fun pathOf(folderId: Long): List<String> {
        val names = ArrayDeque<String>()
        var current = byId[folderId]
        while (current != null) {
            names.addFirst(current.name)
            current = effectiveParent(current)?.let { byId[it] }
        }
        return names
    }

    /** "Lavoro › Progetti", or just the name for a top-level folder. */
    fun pathLabel(folderId: Long): String = pathOf(folderId).joinToString(" › ")

    /** The folder's parent, or null when it is missing or would make a loop. */
    private fun effectiveParent(folder: Folder): Long? {
        val parent = folder.parentId ?: return null
        if (parent !in byId) return null
        // Walk up: reaching the folder again means a loop (e.g. two devices moved A into B and B into A)
        val seen = mutableSetOf(folder.id)
        var current: Long? = parent
        while (current != null) {
            if (!seen.add(current)) return null
            current = byId[current]?.parentId?.takeIf { it in byId }
        }
        return parent
    }

    private companion object {
        val collator: Collator = Collator.getInstance(Locale.ITALIAN).apply { strength = Collator.PRIMARY }
    }
}
