package com.project.paperclip.readaloud

import com.project.paperclip.util.ReaderMode
import com.project.paperclip.util.RichText
import org.jsoup.Jsoup
import java.text.BreakIterator
import java.util.Locale

/** Splits what is read aloud into pieces the speech engine takes one at a time. */
object ReadAloudText {

    /**
     * A piece to speak. [block]: its block of text in the reader page, in the order of
     * [BLOCK_SELECTOR] (the reader marks it while it is read); -1 when it has none (title, note).
     */
    data class Segment(val text: String, val block: Int)

    /**
     * Blocks of text of an article, the same in Jsoup and in the reader page's script: the
     * innermost elements matching it, with some text.
     */
    const val BLOCK_SELECTOR = "p, h1, h2, h3, h4, h5, h6, li, blockquote, pre, figcaption, dt, dd, td, th"

    /** [article] as shown by the reader, so blocks match the page: through `ReaderMode.scriptFree`. */
    fun fromArticle(article: ReaderMode.Article): List<Segment> {
        val body = Jsoup.parseBodyFragment(article.content).body()
        val blocks = body.select(BLOCK_SELECTOR)
            // Element.select includes the element itself: 1 means no matching element inside
            .filter { it.select(BLOCK_SELECTOR).size == 1 && it.text().isNotBlank() }
        val segments = mutableListOf<Segment>()
        article.title.takeIf { it.isNotBlank() }?.let { segments += split(it).map { text -> Segment(text, -1) } }
        if (blocks.isEmpty()) {
            segments += split(body.text()).map { Segment(it, -1) }
        } else {
            blocks.forEachIndexed { index, element -> segments += split(element.text()).map { Segment(it, index) } }
        }
        return segments
    }

    /** A note: its title, then its paragraphs, without the Markdown markers. */
    fun fromNote(title: String, text: String?): List<Segment> {
        val paragraphs = listOf(title) + RichText.strip(text.orEmpty()).split(Regex("\\n\\s*\\n|\\n"))
        return paragraphs.filter { it.isNotBlank() }.flatMap { split(it.trim().removePrefix("• ")) }.map { Segment(it, -1) }
    }

    /** [text] in pieces of at most [max] characters, cut between sentences where possible. */
    fun split(text: String, max: Int = MAX_SEGMENT): List<String> {
        val clean = text.replace(Regex("\\s+"), " ").trim()
        if (clean.length <= max) return listOfNotNull(clean.takeIf { it.isNotEmpty() })
        val pieces = mutableListOf<String>()
        val iterator = BreakIterator.getSentenceInstance(Locale.ROOT).apply { setText(clean) }
        val current = StringBuilder()
        var start = iterator.first()
        var end = iterator.next()
        while (end != BreakIterator.DONE) {
            val sentence = clean.substring(start, end)
            if (current.length + sentence.length > max && current.isNotEmpty()) {
                pieces += current.toString().trim()
                current.clear()
            }
            // A single sentence longer than the limit (a list without full stops): cut it anywhere
            if (sentence.length > max) {
                sentence.chunked(max).forEach { pieces += it.trim() }
            } else {
                current.append(sentence)
            }
            start = end
            end = iterator.next()
        }
        if (current.isNotBlank()) pieces += current.toString().trim()
        return pieces.filter { it.isNotEmpty() }
    }

    /**
     * Rough guess of the language of [text] from its most common short words, so an English
     * article isn't read with an Italian voice. Null when unsure.
     */
    fun guessLanguage(text: String): Locale? {
        val words = text.lowercase(Locale.ROOT).split(Regex("[^\\p{L}']+")).take(2000)
        val scores = STOPWORDS.mapValues { (_, list) -> words.count { it in list } }
        val best = scores.maxByOrNull { it.value } ?: return null
        val total = scores.values.sum()
        return if (best.value >= 5 && best.value * 2 > total) Locale.forLanguageTag(best.key) else null
    }

    private val STOPWORDS = mapOf(
        "it" to setOf("il", "che", "di", "della", "per", "non", "una", "sono", "anche", "gli", "nel", "alla", "questo", "è", "più"),
        "en" to setOf("the", "and", "of", "to", "is", "that", "with", "for", "this", "are", "was", "have", "from", "they", "which"),
        "es" to setOf("el", "los", "las", "que", "del", "por", "una", "para", "como", "pero", "más", "está", "sus", "también", "fue"),
        "fr" to setOf("le", "les", "des", "est", "une", "pour", "dans", "qui", "pas", "sur", "avec", "sont", "mais", "ce", "aux"),
        "de" to setOf("der", "die", "und", "das", "ist", "nicht", "mit", "den", "ein", "eine", "auch", "auf", "für", "sich", "dem")
    )

    /** Well below the engine's limit (TextToSpeech.getMaxSpeechInputLength, 4000). */
    private const val MAX_SEGMENT = 1500
}
