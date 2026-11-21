package com.project.paperclip.desktop.readaloud

import com.project.paperclip.data.model.ArchiveItem
import com.project.paperclip.data.model.ItemContent
import com.project.paperclip.data.model.ItemType
import com.project.paperclip.desktop.data.DesktopRepository
import com.project.paperclip.desktop.reader.Article
import com.project.paperclip.util.RichText
import org.jsoup.Jsoup

/** What is read aloud for an item (phone: `readaloud/ReadAloudText`): its words, without markup. */
object ReadAloudText {
    fun of(item: ArchiveItem, content: ItemContent?): String = when (item.itemType) {
        ItemType.CHECKLIST -> (listOf(item.title) + DesktopRepository.checklistFromJson(item.checklistJson).map { it.text }).joinToString(".\n")
        ItemType.LINK -> Article.fromJson(content?.articleJson)
            ?.let { it.title.ifBlank { item.title } + ".\n" + Jsoup.parse(it.content).wholeText() }
            ?: item.title
        else -> listOf(item.title, RichText.strip(item.description.orEmpty())).filter { it.isNotBlank() }.joinToString(".\n")
    }
}
