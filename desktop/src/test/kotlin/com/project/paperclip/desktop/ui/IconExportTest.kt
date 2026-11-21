package com.project.paperclip.desktop.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.CompositionLocalProvider
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.RRect
import org.jetbrains.skia.Surface
import org.jetbrains.skia.Image as SkiaImage
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Not a check: writes the installer's icon (packaging/paperclip.ico) from [AppIcon] when
 * PAPERCLIP_WRITE_ICON is set, so window, notification area and installer show the same icon.
 * An .ico of PNG images, 16 to 256 px.
 */
@OptIn(ExperimentalTestApi::class)
class IconExportTest {
    @Test
    fun writesTheInstallerIcon() {
        val target = System.getenv("PAPERCLIP_WRITE_ICON")?.takeIf { it.isNotBlank() }?.let(::File)
        assumeTrue("PAPERCLIP_WRITE_ICON not set", target != null)
        val sizes = listOf(16, 24, 32, 48, 64, 128, 256)
        val pngs = sizes.map { size ->
            var png = ByteArray(0)
            runDesktopComposeUiTest(width = size, height = size) {
                setContent {
                    CompositionLocalProvider(LocalDensity provides Density(1f)) {
                        Image(rememberVectorPainter(AppIcon.vector), contentDescription = null, modifier = Modifier.size(size.dp))
                    }
                }
                waitForIdle()
                val captured = SkiaImage.makeFromBitmap(onRoot().captureToImage().asSkiaBitmap())
                // The capture has the window's white behind the rounded square: corners made transparent
                val surface = Surface.makeRasterN32Premul(size, size)
                val inset = size * 4f / 108f
                val radius = size * 20f / 108f
                surface.canvas.clipRRect(RRect.makeLTRB(inset, inset, size - inset, size - inset, radius), true)
                surface.canvas.drawImage(captured, 0f, 0f)
                png = surface.makeImageSnapshot().encodeToData(EncodedImageFormat.PNG)!!.bytes
            }
            size to png
        }
        target!!.parentFile.mkdirs()
        target.writeBytes(ico(pngs))
    }

    private fun ico(images: List<Pair<Int, ByteArray>>): ByteArray {
        val out = ByteArrayOutputStream()
        fun le16(v: Int) = ByteBuffer.allocate(2).order(ByteOrder.LITTLE_ENDIAN).putShort(v.toShort()).array()
        fun le32(v: Int) = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(v).array()
        out.write(le16(0)); out.write(le16(1)); out.write(le16(images.size))
        var offset = 6 + 16 * images.size
        images.forEach { (size, png) ->
            out.write(if (size >= 256) 0 else size); out.write(if (size >= 256) 0 else size)
            out.write(0); out.write(0)
            out.write(le16(1)); out.write(le16(32))
            out.write(le32(png.size)); out.write(le32(offset))
            offset += png.size
        }
        images.forEach { (_, png) -> out.write(png) }
        return out.toByteArray()
    }
}
