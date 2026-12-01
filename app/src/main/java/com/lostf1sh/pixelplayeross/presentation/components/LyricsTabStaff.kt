package com.lostf1sh.pixelplayeross.presentation.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

import com.lostf1sh.pixelplayeross.data.chords.TabStaff

/** Mod: tab drawn as a staff in the app's look: strings, bar lines, frets on their string, remarks such as PM. */
@Composable
internal fun TabStaffView(staff: TabStaff, color: Color, fontFamily: androidx.compose.ui.text.font.FontFamily?, modifier: Modifier = Modifier) {
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer(cacheSize = 64)
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val width = constraints.maxWidth.toFloat()
        val fret = TextStyle(fontFamily = fontFamily, fontWeight = FontWeight.Bold, fontSize = 12.sp)
        val small = TextStyle(fontFamily = fontFamily, fontWeight = FontWeight.Bold, fontSize = 10.sp)
        val gapLine = with(density) { 15.dp.toPx() }
        val lane = if (staff.marks.isEmpty()) 0f else with(density) { 18.dp.toPx() }
        val rowGap = with(density) { 26.dp.toPx() }
        val namesW = staff.names.maxOf { measurer.measure(it, small).size.width } + with(density) { 10.dp.toPx() }
        // As many bars on a row as fit with at least 6.5 dp a column; the row then spreads to the full width (at most 11 dp).
        val minUnit = with(density) { 7.5.dp.toPx() }
        val maxUnit = with(density) { 12.dp.toPx() }
        val pad = with(density) { 6.dp.toPx() }
        val room = width - namesW
        val rows = remember(staff, room) {
            val out = mutableListOf<List<Int>>()
            var row = mutableListOf<Int>()
            var cols = 0
            staff.bars.forEachIndexed { i, b ->
                if (row.isNotEmpty() && (cols + b.columns) * minUnit + (row.size + 1) * 2 * pad > room) { out += row; row = mutableListOf(); cols = 0 }
                row += i
                cols += b.columns
            }
            if (row.isNotEmpty()) out += row
            out
        }
        val strings = staff.names.size
        val rowH = (strings - 1) * gapLine + lane
        val height = rows.size * rowH + (rows.size - 1) * rowGap + with(density) { 10.dp.toPx() }
        val firstColumn = remember(staff) { staff.bars.runningFold(0) { a, b -> a + b.columns + 1 } }
        Canvas(Modifier.fillMaxWidth().height(with(density) { height.toDp() })) {
            val line = color.copy(alpha = color.alpha * 0.35f)
            val stroke = 1.dp.toPx()
            rows.forEachIndexed { r, barsOnRow ->
                val top = with(density) { 5.dp.toPx() } + r * (rowH + rowGap)
                val cols = barsOnRow.sumOf { staff.bars[it].columns }
                val unit = ((room - barsOnRow.size * 2 * pad) / cols).coerceAtMost(maxUnit)
                // The names of the strings at the start of every row.
                staff.names.forEachIndexed { s, n ->
                    val t = measurer.measure(n, small)
                    drawText(t, color = line.copy(alpha = color.alpha * 0.7f), topLeft = Offset(0f, top + s * gapLine - t.size.height / 2f))
                }
                // Where each note is drawn, so the string lines stop around it.
                val gaps = Array(strings) { mutableListOf<Pair<Float, Float>>() }
                val drawn = mutableListOf<Triple<androidx.compose.ui.text.TextLayoutResult, Offset, Int>>()
                var x = namesW
                val barX = mutableListOf(x)
                val barStart = mutableMapOf<Int, Pair<Float, Float>>()
                for (b in barsOnRow) {
                    val bar = staff.bars[b]
                    barStart[b] = x + pad to unit
                    for (note in bar.notes) {
                        val t = measurer.measure(note.text, if (note.text.length == 1 && !note.text[0].isDigit()) small else fret)
                        val cx = x + pad + (note.column + note.span / 2f) * unit
                        val y = top + note.string * gapLine
                        val half = t.size.width / 2f + 2.dp.toPx()
                        gaps[note.string] += (cx - half) to (cx + half)
                        drawn += Triple(t, Offset(cx - t.size.width / 2f, y - t.size.height / 2f), note.string)
                    }
                    x += bar.columns * unit + 2 * pad
                    barX += x
                }
                val end = x
                for (s in 0 until strings) {
                    val y = top + s * gapLine
                    var from = namesW
                    for ((a, b) in gaps[s].sortedBy { it.first }) {
                        if (a > from) drawLine(line, Offset(from, y), Offset(a, y), stroke)
                        from = maxOf(from, b)
                    }
                    if (end > from) drawLine(line, Offset(from, y), Offset(end, y), stroke)
                }
                for (bx in barX) drawLine(line, Offset(bx, top), Offset(bx, top + (strings - 1) * gapLine), stroke)
                for ((t, at, _) in drawn) drawText(t, color = color, topLeft = at)
                // Remarks under the strings, over the stretch they cover on this row.
                for (m in staff.marks) {
                    for (b in barsOnRow) {
                        val (bx, u) = barStart[b] ?: continue
                        val first = firstColumn[b]
                        val last = first + staff.bars[b].columns - 1
                        val a = maxOf(m.from, first)
                        val z = minOf(m.to, last)
                        // A remark that runs a column or two past a bar line (tab is often off by one) doesn't spill over.
                        if (a > z || (m.from < first && z - a < 2)) continue
                        val y = top + (strings - 1) * gapLine + lane * 0.7f
                        val x0 = bx + (a - first) * u
                        val x1 = bx + (z - first + 1) * u
                        var lineFrom = x0
                        if (m.from >= first) {
                            val t = measurer.measure(m.label, small)
                            drawText(t, color = line.copy(alpha = color.alpha * 0.8f), topLeft = Offset(x0, y - t.size.height / 2f))
                            lineFrom = x0 + t.size.width + 4.dp.toPx()
                        }
                        if (x1 > lineFrom) drawLine(line, Offset(lineFrom, y), Offset(x1, y), stroke, pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 3.dp.toPx())))
                    }
                }
            }
        }
    }
}
