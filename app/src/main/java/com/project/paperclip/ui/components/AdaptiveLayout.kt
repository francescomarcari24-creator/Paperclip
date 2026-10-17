package com.project.paperclip.ui.components

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Max width of forms and reading content: wider lines are hard to read on tablets. */
val READABLE_CONTENT_WIDTH = 720.dp

/** Width from which screens with two lists show them side by side. */
val TWO_PANE_MIN_WIDTH = 840.dp

/**
 * Fills the width on phones; on wider screens caps it at [maxWidth] and centers the content.
 * Placed after `verticalScroll`, the scrollable area still spans the whole screen, so the
 * side margins scroll too.
 */
fun Modifier.readableWidth(maxWidth: Dp = READABLE_CONTENT_WIDTH): Modifier =
    fillMaxWidth()
        .wrapContentWidth(Alignment.CenterHorizontally)
        .widthIn(max = maxWidth)
        .fillMaxWidth()
