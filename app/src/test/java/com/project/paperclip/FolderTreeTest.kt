package com.project.paperclip

import com.project.paperclip.data.model.Folder
import com.project.paperclip.data.model.FolderTree
import org.junit.Assert.assertEquals
import org.junit.Test

class FolderTreeTest {

    private val folders = listOf(
        Folder(id = 1, name = "Lavoro"),
        Folder(id = 2, name = "Progetti", parentId = 1),
        Folder(id = 3, name = "Archivio", parentId = 2),
        Folder(id = 4, name = "Casa"),
        Folder(id = 5, name = "Clienti", parentId = 1)
    )

    @Test
    fun entriesAreDepthFirstAndSortedByName() {
        val entries = FolderTree(folders).entries.map { it.folder.name to it.depth }
        assertEquals(
            listOf("Casa" to 0, "Lavoro" to 0, "Clienti" to 1, "Progetti" to 1, "Archivio" to 2),
            entries
        )
    }

    @Test
    fun folderIncludesAllItsSubfolders() {
        val tree = FolderTree(folders)
        assertEquals(setOf(1L, 2L, 3L, 5L), tree.withDescendants(1))
        assertEquals(setOf(3L), tree.withDescendants(3))
    }

    @Test
    fun pathGoesFromTopLevelDown() {
        assertEquals("Lavoro › Progetti › Archivio", FolderTree(folders).pathLabel(3))
    }

    @Test
    fun missingParentMakesTopLevel() {
        val tree = FolderTree(listOf(Folder(id = 7, name = "Orfana", parentId = 99)))
        assertEquals(listOf(0), tree.entries.map { it.depth })
        assertEquals(listOf("Orfana"), tree.pathOf(7))
    }

    @Test
    fun loopStillShowsEveryFolderOnce() {
        val tree = FolderTree(listOf(Folder(id = 1, name = "A", parentId = 2), Folder(id = 2, name = "B", parentId = 1)))
        assertEquals(setOf(1L, 2L), tree.entries.map { it.folder.id }.toSet())
        assertEquals(2, tree.entries.size)
    }
}
