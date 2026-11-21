package com.project.paperclip.desktop.reader

import com.project.paperclip.data.model.ItemType
import com.project.paperclip.desktop.BackupImport
import com.project.paperclip.desktop.DesktopStorage
import com.project.paperclip.desktop.ui.MediaFiles
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** The PDFs of a real backup open, render and give their text with boxes. */
class PdfFileTest {
    @Test(timeout = 300_000)
    fun rendersThePdfsOfABackup() = runBlocking {
        val path = System.getenv("PAPERCLIP_TEST_BACKUP")
        assumeTrue("PAPERCLIP_TEST_BACKUP not set", !path.isNullOrBlank())
        System.setProperty("paperclip.dataDir", Files.createTempDirectory("paperclip-pdf").toString())
        BackupImport.import(File(path!!), System.getenv("PAPERCLIP_TEST_BACKUP_PASSWORD")?.takeIf { it.isNotEmpty() }?.toCharArray())
        val pdfs = DesktopStorage.database.archiveDao().getAllItems().filter { it.itemType == ItemType.PDF }
        pdfs.forEach { item ->
            val file = MediaFiles.resolve(item.contentUrl) ?: return@forEach
            PdfFile(file).use { pdf ->
                val (w, h) = pdf.pageSize(0)
                val started = System.currentTimeMillis()
                val image = pdf.render(0, 1100f / w)
                val chars = pdf.characters(0)
                println("${item.title}: ${pdf.pageCount} pages, ${w}x$h pt, rendered ${image.width}x${image.height} in ${System.currentTimeMillis() - started} ms, ${chars.size} chars")
                assertTrue(image.width > 1000)
                if (chars.size > 10) {
                    val sel = pdf.selection(0, 0, 10)
                    println("  first chars: ${sel?.first} in ${sel?.second?.size} boxes")
                }
            }
        }
    }
}
