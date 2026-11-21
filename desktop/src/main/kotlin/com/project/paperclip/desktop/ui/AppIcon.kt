package com.project.paperclip.desktop.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

/**
 * The app's icon, drawn like the phone's launcher icon (res/drawable/ic_launcher_foreground.xml:
 * the same wire, tilted by 40°, on the launcher's colors), for the window, the notification area
 * and the installer (packaging/paperclip.ico, made from it by IconExportTest).
 */
object AppIcon {
    private val background = Color(0xFFEADDFF)
    private val foreground = Color(0xFF4F378B)
    private const val CLIP = "M49,33 L49,71 A5,5 0 0 0 59,71 L59,32 A8,8 0 0 0 43,32 L43,73 A11,11 0 0 0 65,73 L65,27"

    /** On a rounded square of the launcher's background. */
    val vector: ImageVector by lazy { build(withBackground = true) }

    /** The wire alone, in [foreground], for small sizes on any background. */
    val glyph: ImageVector by lazy { build(withBackground = false) }

    private fun build(withBackground: Boolean): ImageVector = ImageVector.Builder(
        name = "Paperclip",
        defaultWidth = 108.dp,
        defaultHeight = 108.dp,
        viewportWidth = 108f,
        viewportHeight = 108f
    ).apply {
        if (withBackground) {
            addPath(
                pathData = PathParser().parsePathString("M24,4 H84 A20,20 0 0 1 104,24 V84 A20,20 0 0 1 84,104 H24 A20,20 0 0 1 4,84 V24 A20,20 0 0 1 24,4 Z").toNodes(),
                fill = SolidColor(background)
            )
        }
        // A little larger than on the phone, where the launcher crops a third of the icon
        addGroup(rotate = 40f, pivotX = 54f, pivotY = 54f, scaleX = 1.25f, scaleY = 1.25f)
        addPath(
            pathData = PathParser().parsePathString(CLIP).toNodes(),
            stroke = SolidColor(foreground),
            strokeLineWidth = 5f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round
        )
        clearGroup()
    }.build()
}
