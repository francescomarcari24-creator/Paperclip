package com.project.paperclip.ui.addedit

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.FormatListBulleted
import androidx.compose.material.icons.filled.FormatBold
import androidx.compose.material.icons.filled.FormatItalic
import androidx.compose.material.icons.filled.FormatQuote
import androidx.compose.material.icons.filled.FormatStrikethrough
import androidx.compose.material.icons.filled.Title
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue

/**
 * Formatting buttons under the note field. They write the markers `RichText` reads (**, *, ~~,
 * "# ", "- ", "> "), so the text stays plain and readable everywhere.
 */
@Composable
fun RichTextToolbar(value: TextFieldValue, onValueChange: (TextFieldValue) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
    ) {
        ToolbarButton(Icons.Default.FormatBold, "Grassetto") { onValueChange(wrapSelection(value, "**")) }
        ToolbarButton(Icons.Default.FormatItalic, "Corsivo") { onValueChange(wrapSelection(value, "*")) }
        ToolbarButton(Icons.Default.FormatStrikethrough, "Barrato") { onValueChange(wrapSelection(value, "~~")) }
        ToolbarButton(Icons.Default.Title, "Titolo") { onValueChange(toggleLinePrefix(value, "# ")) }
        ToolbarButton(Icons.AutoMirrored.Filled.FormatListBulleted, "Elenco puntato") { onValueChange(toggleLinePrefix(value, "- ")) }
        ToolbarButton(Icons.Default.FormatQuote, "Citazione") { onValueChange(toggleLinePrefix(value, "> ")) }
    }
}

@Composable
private fun ToolbarButton(icon: ImageVector, description: String, onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        Icon(icon, contentDescription = description, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/**
 * Puts [marker] around the selection, or removes it when the selection is already wrapped.
 * Without a selection it inserts an empty pair with the cursor in between, ready to type.
 */
internal fun wrapSelection(value: TextFieldValue, marker: String): TextFieldValue {
    val text = value.text
    val start = value.selection.min
    val end = value.selection.max
    val before = text.substring(0, start)
    val selected = text.substring(start, end)
    val after = text.substring(end)
    if (before.endsWith(marker) && after.startsWith(marker)) {
        return TextFieldValue(
            text = before.dropLast(marker.length) + selected + after.drop(marker.length),
            selection = TextRange(start - marker.length, end - marker.length)
        )
    }
    return TextFieldValue(
        text = before + marker + selected + marker + after,
        selection = TextRange(start + marker.length, end + marker.length)
    )
}

/** Adds [prefix] to every line touched by the selection, or removes it if they all have it. */
internal fun toggleLinePrefix(value: TextFieldValue, prefix: String): TextFieldValue {
    val text = value.text
    val lineStart = text.lastIndexOf('\n', (value.selection.min - 1).coerceAtLeast(-1)).let { if (it < 0) 0 else it + 1 }
    val lineEnd = text.indexOf('\n', value.selection.max).let { if (it < 0) text.length else it }
    val lines = text.substring(lineStart, lineEnd).split('\n')
    val remove = lines.all { it.startsWith(prefix) }
    // Another line style (a heading turning into a bullet) is replaced, not stacked
    val otherPrefixes = LINE_PREFIXES - prefix
    val newLines = lines.map { line ->
        if (remove) line.removePrefix(prefix)
        else prefix + (otherPrefixes.firstOrNull { line.startsWith(it) }?.let { line.removePrefix(it) } ?: line)
    }
    val block = newLines.joinToString("\n")
    val newText = text.substring(0, lineStart) + block + text.substring(lineEnd)
    val delta = block.length - (lineEnd - lineStart)
    // Cursor at the end of the edited lines: where one keeps typing
    val cursor = (value.selection.max + delta).coerceIn(lineStart, lineStart + block.length)
    return TextFieldValue(newText, TextRange(cursor))
}

private val LINE_PREFIXES = listOf("# ", "## ", "- ", "* ", "> ")
