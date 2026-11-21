package com.project.paperclip.desktop

import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.test.captureToImage
import com.project.paperclip.data.model.ItemType
import com.project.paperclip.desktop.data.DesktopRepository
import com.project.paperclip.desktop.ui.ArchiveState
import com.project.paperclip.desktop.ui.MainLayout
import com.project.paperclip.desktop.ui.PaperclipTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * Not a check: renders the window offscreen on a real backup and saves PNGs into
 * PAPERCLIP_SCREENSHOTS, to look at the UI without a screen. Skipped when either is not set.
 */
@OptIn(ExperimentalTestApi::class)
class ScreenshotTest {

    @Test(timeout = 300_000)
    fun rendersTheWindow() {
        val out = System.getenv("PAPERCLIP_SCREENSHOTS")?.takeIf { it.isNotBlank() }?.let(::File)
        val backup = System.getenv("PAPERCLIP_TEST_BACKUP")?.takeIf { it.isNotBlank() }?.let(::File)
        assumeTrue("PAPERCLIP_SCREENSHOTS / PAPERCLIP_TEST_BACKUP not set", out != null && backup != null)
        out!!.mkdirs()
        System.setProperty("paperclip.dataDir", Files.createTempDirectory("paperclip-shots").toString())
        runBlocking { BackupImport.import(backup!!, System.getenv("PAPERCLIP_TEST_BACKUP_PASSWORD")?.takeIf { it.isNotEmpty() }?.toCharArray()) }

        val services = AppServices()
        val repository = services.repository
        val state = ArchiveState(repository, CoroutineScope(SupervisorJob() + Dispatchers.Default))
        val actions = com.project.paperclip.desktop.ui.FileActions(services) {}
        val all = runBlocking { DesktopStorage.database.archiveDao().getAllItems() }.filter { it.deletedAt == null && !it.isPrivate }

        runDesktopComposeUiTest(width = 1400, height = 900) {
            setContent {
                PaperclipTheme {
                    Surface(Modifier.fillMaxSize()) {
                        MainLayout(
                            state, null, FocusRequester(), false, {}, {}, {}, {}, {}, {}, {}, {}, {},
                            settings = { com.project.paperclip.desktop.ui.SettingsPane(services, actions, state, onClose = {}, onMessage = {}) }
                        )
                    }
                }
            }
            fun shot(name: String, waitSteps: Int = 6) {
                // Images and flows load in the background
                repeat(waitSteps) { Thread.sleep(500); waitForIdle() }
                val bitmap = onRoot().captureToImage().asSkiaBitmap()
                File(out, "$name.png").writeBytes(Image.makeFromBitmap(bitmap).encodeToData(EncodedImageFormat.PNG)!!.bytes)
            }
            shot("01_feed")
            listOf(ItemType.NOTE, ItemType.CHECKLIST, ItemType.LINK, ItemType.PHOTO).forEach { type ->
                all.firstOrNull { it.itemType == type }?.let {
                    state.open(it.id)
                    shot("02_detail_${type.name.lowercase()}")
                }
            }
            all.firstOrNull { it.itemType == ItemType.NOTE }?.let {
                state.edit(it.id, it.itemType)
                shot("03_editor_note")
            }
            state.create(ItemType.CHECKLIST)
            shot("03_editor_new_checklist")
            state.closePane()
            state.query.value = "a"
            shot("04_search")
            state.query.value = ""
            val everything = runBlocking { DesktopStorage.database.archiveDao().getAllItems() }
            val withArticle = everything.firstOrNull { item ->
                item.itemType == ItemType.LINK && runBlocking { DesktopStorage.database.itemContentDao().get(item.id)?.articleJson } != null
            }
            withArticle?.let {
                state.pane.value = com.project.paperclip.desktop.ui.Pane.Reader(it.id)
                shot("05_reader", waitSteps = 10)
            }
            all.firstOrNull { it.itemType == ItemType.PDF }?.let {
                state.pane.value = com.project.paperclip.desktop.ui.Pane.Pdf(it.id)
                shot("06_pdf", waitSteps = 16)
            }
            state.pane.value = com.project.paperclip.desktop.ui.Pane.Settings
            shot("07_settings")
            state.closePane()
            state.items.value.take(3).forEach { state.click(it.item.id, ctrl = true, shift = false) }
            shot("08_selection")
            state.clearSelection()
            state.pane.value = com.project.paperclip.desktop.ui.Pane.Highlights
            shot("09_highlights")
            state.pane.value = com.project.paperclip.desktop.ui.Pane.Drawing(null)
            shot("10_drawing")
            state.pane.value = com.project.paperclip.desktop.ui.Pane.Recorder
            shot("11_recorder")
        }
    }
}
