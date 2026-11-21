package com.project.paperclip.desktop

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.project.paperclip.data.model.ItemType
import com.project.paperclip.desktop.data.DesktopDatabase
import com.project.paperclip.desktop.data.DesktopRepository
import com.project.paperclip.desktop.media.WindowsCamera
import com.project.paperclip.desktop.ui.DrawStroke
import com.project.paperclip.desktop.ui.DrawingTools
import com.project.paperclip.desktop.ui.MediaFiles
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.apache.pdfbox.Loader
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.jetbrains.skia.Surface
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import java.io.File
import java.nio.file.Files
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.DataLine
import javax.sound.sampled.TargetDataLine

/** Items the PC creates itself, in the phone's formats. */
class CreateTypesTest {
    companion object {
        @JvmStatic
        @BeforeClass
        fun useTemporaryArchive() {
            System.setProperty("paperclip.dataDir", Files.createTempDirectory("paperclip-create").toString())
        }
    }

    private fun pixel(path: String, x: Int, y: Int): Int {
        val image = Image.makeFromEncoded(MediaFiles.resolve(path)!!.readBytes())
        val bitmap = Bitmap.makeFromImage(image)
        return bitmap.getColor(x, y)
    }

    private fun picture(width: Int, height: Int, color: Color): File {
        val surface = Surface.makeRasterN32Premul(width, height)
        surface.canvas.clear(color.toArgb())
        val file = File.createTempFile("paperclip-pic", ".jpg")
        file.writeBytes(surface.makeImageSnapshot().encodeToData(EncodedImageFormat.JPEG, 90)!!.bytes)
        return file
    }

    @Test
    fun aDrawingIsASquarePngOnWhiteLikeThePhones() {
        // A black dot in the middle, a red line across the top
        val path = DrawingTools.export(
            null,
            listOf(
                DrawStroke(listOf(Offset(0.5f, 0.5f)), Color.Black.toArgb(), 0.03f),
                DrawStroke(listOf(Offset(0.1f, 0.1f), Offset(0.9f, 0.1f)), Color.Red.toArgb(), 0.03f)
            ),
            photo = false
        )
        assertTrue(path, path.endsWith(".png") && "/media/drawing_" in path)
        val image = Image.makeFromEncoded(MediaFiles.resolve(path)!!.readBytes())
        assertEquals(DrawingTools.SIZE_PX, image.width)
        assertEquals(DrawingTools.SIZE_PX, image.height)
        assertEquals(Color.White.toArgb(), pixel(path, 10, 1000))
        assertEquals(Color.Black.toArgb(), pixel(path, 540, 540))
        assertEquals(Color.Red.toArgb(), pixel(path, 540, 108))
    }

    @Test
    fun drawingOnAPhotoKeepsItsSize() {
        val photo = Image.makeFromEncoded(picture(800, 600, Color.Blue).readBytes())
        val path = DrawingTools.export(photo, listOf(DrawStroke(listOf(Offset(0.5f, 0.5f)), Color.Yellow.toArgb(), 0.05f)), photo = true)
        assertTrue(path.endsWith(".jpg"))
        val image = Image.makeFromEncoded(MediaFiles.resolve(path)!!.readBytes())
        assertEquals(800 to 600, image.width to image.height)
    }

    @Test
    fun picturesBecomeOnePdfWithAPagePerPicture() = runBlocking {
        val db = DesktopDatabase.inMemory()
        val repository = DesktopRepository(db, DesktopStorage.mediaDir)
        val id = FileImport.imagesToPdf(listOf(picture(600, 800, Color.White), picture(800, 600, Color.Gray)), repository, null, "Scansione")
        val item = db.archiveDao().getItemWithDetailsById(id)!!.item
        assertEquals(ItemType.PDF, item.itemType)
        Loader.loadPDF(MediaFiles.resolve(item.contentUrl)!!).use { pdf ->
            assertEquals(2, pdf.numberOfPages)
            assertTrue(pdf.getPage(0).mediaBox.height > pdf.getPage(0).mediaBox.width)
            assertTrue(pdf.getPage(1).mediaBox.width > pdf.getPage(1).mediaBox.height)
        }
    }

    /** Only whether Java sees a microphone: nothing is recorded. */
    @Test
    fun theMicrophoneCanBeOpenedByJava() {
        val info = DataLine.Info(TargetDataLine::class.java, AudioFormat(22_050f, 16, 1, true, false))
        println("Microfono disponibile: ${AudioSystem.isLineSupported(info)}")
    }

    @Test
    fun theCameraRollIsFound() {
        val roll = WindowsCamera(CoroutineScope(Dispatchers.Default)) {}.cameraRoll
        println("Rullino: $roll")
        assertNotNull(roll)
    }
}
