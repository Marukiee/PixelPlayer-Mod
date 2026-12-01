package com.lostf1sh.pixelplayeross.data.chords

/**
 * Mod: the lyrics as the chord code sees them: each line's text and when it starts. Made from the lyrics shown on the
 * lyrics page, so the chords land on exactly those lines.
 */
data class Line(val ms: Long, val text: String)

data class Words(val lines: List<Line>, val synced: Boolean)

/** A piece of a word: the chord played on its first letter, if any. */
data class ChordPiece(val chord: String?, val text: String)

/** A line's words, each split where a chord falls inside it, so a word and its chords always wrap together. */
fun chordWords(parts: List<ChordPart>): List<List<ChordPiece>> {
    val words = mutableListOf<List<ChordPiece>>()
    var word = mutableListOf<ChordPiece>()
    var pending: String? = null
    fun end() { if (word.isNotEmpty()) { words += word; word = mutableListOf() } }
    for (part in parts) {
        if (part.chord != null) {
            pending?.let { end(); words += listOf(ChordPiece(it, "")) }
            pending = part.chord
        }
        for (c in part.text) {
            when {
                c == ' ' -> end()
                pending != null -> { word += ChordPiece(pending, c.toString()); pending = null }
                word.isEmpty() -> word += ChordPiece(null, c.toString())
                else -> word[word.size - 1] = word.last().let { it.copy(text = it.text + c) }
            }
        }
    }
    end()
    pending?.let { words += listOf(ChordPiece(it, "")) }
    return words
}
