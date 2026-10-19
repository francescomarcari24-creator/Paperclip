package com.project.paperclip.ui.components

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Indentation of a subfolder in folder lists and menus, per level of depth. */
val FOLDER_INDENT: Dp = 20.dp

/** Content padding of a folder's DropdownMenuItem: the default 12dp, plus its depth's indentation. */
fun folderMenuItemPadding(depth: Int): PaddingValues =
    PaddingValues(start = 12.dp + FOLDER_INDENT * depth, end = 12.dp)
