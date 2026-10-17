package com.project.paperclip.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

// Material's Outlined.Mic has such a small hole that it looks identical to Filled.Mic,
// so both variants are drawn here with the same geometry: only the capsule changes.

// Same line weight as Material's outlined icons
private const val STROKE = 2f

/** Microphone with a hollow capsule. */
val MicOutlined: ImageVector by lazy {
    micIcon("MicOutlined") {
        path(stroke = SolidColor(Color.Black), strokeLineWidth = STROKE) {
            // Capsule outline, inset by half the stroke so its outer edge matches the filled one
            moveTo(9.5f, 5.5f)
            arcTo(2.5f, 2.5f, 0f, false, true, 14.5f, 5.5f)
            lineTo(14.5f, 11f)
            arcTo(2.5f, 2.5f, 0f, false, true, 9.5f, 11f)
            close()
        }
    }
}

/** Microphone with a solid capsule. */
val MicFilled: ImageVector by lazy {
    micIcon("MicFilled") {
        path(fill = SolidColor(Color.Black)) {
            moveTo(8.5f, 5.5f)
            arcTo(3.5f, 3.5f, 0f, false, true, 15.5f, 5.5f)
            lineTo(15.5f, 11f)
            arcTo(3.5f, 3.5f, 0f, false, true, 8.5f, 11f)
            close()
        }
    }
}

private fun micIcon(name: String, capsule: ImageVector.Builder.() -> Unit): ImageVector =
    ImageVector.Builder(
        name = name,
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).apply {
        capsule()
        // Holder and stem, shared by both variants
        path(
            stroke = SolidColor(Color.Black),
            strokeLineWidth = STROKE,
            strokeLineCap = StrokeCap.Round
        ) {
            holder()
        }
    }.build()

private fun PathBuilder.holder() {
    moveTo(5.75f, 11f)
    arcTo(6.25f, 6.25f, 0f, false, false, 18.25f, 11f)
    moveTo(12f, 17.25f)
    lineTo(12f, 21f)
}
