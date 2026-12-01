package com.lostf1sh.pixelplayeross.data.chords

/**
 * Tab as a staff in the app's own look instead of dashes: thin string
 * lines with their names, thin bar lines, the frets in the app's letter on their string (the line stops around them),
 * and "PM" and the like as a label with a dotted line under the strings. A tab too wide for the screen is broken at its
 * bar lines into rows, as a tab book does. Null when the text isn't tab with string lines ("e|---").
 * Mod: ported from the companion music app (commit 6f686bf), so both apps draw tab the same way.
 */
class TabStaff private constructor(val names: List<String>, val bars: List<Bar>, val marks: List<Mark>) {
    /** A bar: how many columns of the tab it spans, and the notes in it (column within the bar, string, what is played). */
    class Bar(val columns: Int, val notes: List<Note>)
    class Note(val column: Int, val string: Int, val text: String, val span: Int)
    /** A remark over a stretch, such as palm muting: its label and the columns it covers (counted over the whole tab). */
    class Mark(val label: String, val from: Int, val to: Int)

    companion object {
        private val stringLine = Regex("""^\s*([A-Ga-g][#b]?)\s*\|(.*)$""")

        fun parse(text: String): TabStaff? {
            val lines = text.split('\n').map { it.trimEnd() }.filter { it.isNotBlank() }
            val found = lines.map { stringLine.find(it) }
            val at = lines.indices.filter { found[it] != null }
            if (at.size < 2) return null
            val names = at.map { found[it]!!.groupValues[1] }
            // Two staffs written one under the other (e B G D A E, then e B G D A E again) are one staff that goes on: the
            // shortest run of names that repeats is one staff, also when a name comes twice in it (E B G D A E).
            val size = (2..names.size).firstOrNull { p -> names.size % p == 0 && names.indices.all { names[it] == names[it % p] } } ?: names.size
            val bars = mutableListOf<Bar>()
            val marks = mutableListOf<Mark>()
            for (k in 0 until names.size / size) {
                val rows = at.subList(k * size, (k + 1) * size)
                val next = if ((k + 1) * size < at.size) at[(k + 1) * size] else lines.size
                // Remarks belong to the staff they are written under.
                val remarks = (rows.first() until next).filter { found[it] == null }.map { lines[it] }
                staff(rows.map { found[it]!! }, remarks, base = bars.sumOf { it.columns + 1 }, bars, marks)
            }
            return TabStaff(names.take(size), bars, marks)
        }

        /** One staff's bars and remarks, added to [bars] and [marks]; [base] is where it starts in the whole tab's columns. */
        private fun staff(strings: List<MatchResult>, remarks: List<String>, base: Int, bars: MutableList<Bar>, marks: MutableList<Mark>) {
            val bodies = strings.map { it.groupValues[2] }
            // Where the body starts in the raw line, so remark lines (written under the strings) line up with it.
            val offset = strings.first().let { m -> m.range.first + m.value.indexOf('|') + 1 }
            val width = bodies.maxOf { it.length }
            var start = 0
            var notes = mutableListOf<Note>()
            var c = 0
            while (c < width) {
                if (bodies.any { it.getOrNull(c) == '|' }) {
                    if (c > start) bars += Bar(c - start, notes)
                    notes = mutableListOf()
                    start = c + 1
                    c++
                    continue
                }
                bodies.forEachIndexed { s, body ->
                    val ch = body.getOrNull(c) ?: return@forEachIndexed
                    val starts = ch.isDigit() && body.getOrNull(c - 1)?.isDigit() != true
                    if (starts) {
                        var end = c
                        while (body.getOrNull(end + 1)?.isDigit() == true) end++
                        notes += Note(c - start, s, body.substring(c, end + 1), end - c + 1)
                    } else if (ch in "xX") notes += Note(c - start, s, "\u00D7", 1)
                    else if (ch in "hpbr/\\~s") notes += Note(c - start, s, ch.toString(), 1)
                }
                c++
            }
            if (width > start) bars += Bar(width - start, notes)
            // Remarks: a word (PM, let ring) followed by dashes up to where it ends.
            for (line in remarks) {
                Regex("""([A-Za-z.][A-Za-z. ]*?)(-+\|?|\s*$)""").findAll(line).forEach { m ->
                    val label = m.groupValues[1].trim()
                    if (label.isNotEmpty()) marks += Mark(label, base + m.range.first - offset, base + m.range.last - offset)
                }
            }
        }
    }
}
