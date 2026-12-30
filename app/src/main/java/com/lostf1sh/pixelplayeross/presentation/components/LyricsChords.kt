package com.lostf1sh.pixelplayeross.presentation.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import com.lostf1sh.pixelplayeross.R
import com.lostf1sh.pixelplayeross.data.chords.ChordKind
import com.lostf1sh.pixelplayeross.data.chords.ChordLine
import com.lostf1sh.pixelplayeross.data.chords.ChordLyrics
import com.lostf1sh.pixelplayeross.data.chords.ChordRepository
import com.lostf1sh.pixelplayeross.data.chords.ChordShapes
import com.lostf1sh.pixelplayeross.data.chords.ChordSheet
import com.lostf1sh.pixelplayeross.data.chords.ChordTimeline
import com.lostf1sh.pixelplayeross.data.chords.Voicing
import com.lostf1sh.pixelplayeross.data.chords.chordWords
import com.lostf1sh.pixelplayeross.data.chords.repeated
import com.lostf1sh.pixelplayeross.data.model.Song
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlin.math.roundToInt

/**
 * Mod: chords with the lyrics. The lyrics stay as they are; with chords on, room opens above each line of text and the
 * chords stand there over their letter, so switching them changes no word. Lines the lyrics don't have (part names, an
 * intro of only chords, tab) open between the lines. Without synced lyrics the chord sheet is shown on its own.
 */
@HiltViewModel
class LyricsChordsViewModel @Inject constructor(val repository: ChordRepository) : ViewModel() {
    val on = repository.on
    val allGreen = repository.allGreen
    val entries = repository.entries
    val settings = repository.settings

    fun setOn(value: Boolean) = repository.setOn(value)
    fun simplify(song: Song) = repository.simplify(song)
    fun setSimplify(song: Song, value: Boolean) = repository.setSimplify(song, value)
    val messages = repository.messages
    val folderLabel = repository.folderLabel
    fun setAllGreen(value: Boolean) = repository.setAllGreen(value)
    fun chooseFolder(uri: android.net.Uri?) = repository.chooseFolder(uri)
    fun hasChords(song: Song) = repository.entry(song) != null
    fun editText(song: Song) = repository.editText(song)
    fun save(song: Song, sheet: ChordSheet) = repository.save(song, sheet)
    fun remove(song: Song) = repository.remove(song)
    fun versions(song: Song) = repository.versions(song)
    fun read(ref: String) = repository.read(ref)
    fun restore(song: Song, version: com.lostf1sh.pixelplayeross.data.chords.ChordFolder.Item) = repository.restore(song, version)
    fun reload() = repository.reload()
    fun shapes(song: Song): ChordSheet? = repository.shapes(song)
    fun capo(song: Song): Int = repository.sheet(song)?.let { repository.capo(song, it) } ?: 0
    fun shift(song: Song): Int = repository.shift(song)
    fun setCapo(song: Song, value: Int) = repository.setCapo(song, value)
    fun setShift(song: Song, value: Int) = repository.setShift(song, value)
    fun variant(chord: String) = repository.variant(chord)
    fun setVariant(chord: String, index: Int) = repository.setVariant(chord, index)
}

/** How the chords over a lyric line look and behave, the same for every line of the song. */
class LyricChordsSpec(
    /** 0 with chords off, 1 with them on, in between while they open or close. Read only while placing and drawing. */
    val unfold: () -> Float,
    /** The chords of the line playing now. */
    val playingColor: Color,
    /** Every chord in [playingColor] (dimmer on the other lines) instead of the words' colour. */
    val allGreen: Boolean,
    val onChord: (String) -> Unit,
)

/** The chord names over a lyric line: as bold as the words, a little smaller. */
internal fun chordOverStyle(lyricStyle: TextStyle): TextStyle {
    val size = if (lyricStyle.fontSize.isSpecified) lyricStyle.fontSize.value else 22f
    return TextStyle(fontFamily = lyricStyle.fontFamily, fontWeight = FontWeight.Bold, fontSize = (size * CHORD_SCALE).sp)
}

/** The room a line of chords takes above its words, in sp of the lyrics' size. */
internal fun chordRoomSp(lyricStyle: TextStyle): Float =
    (if (lyricStyle.fontSize.isSpecified) lyricStyle.fontSize.value else 22f) * CHORD_ROOM_SCALE

private const val CHORD_SCALE = 0.72f
private const val CHORD_ROOM_SCALE = 1.16f

/** Room [room] (px, already opened as far as it is) above what this wraps, without composing again. */
internal fun Modifier.chordRoom(room: () -> Float): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints)
    val extra = room().roundToInt().coerceAtLeast(0)
    layout(placeable.width, placeable.height + extra) { placeable.place(0, extra) }
}

/**
 * A row that opens as the chords come in and closes as they go: its room grows from nothing, so what is below moves
 * smoothly, and it fades in. Read while laying out, so the switch costs no recomposition.
 */
internal fun Modifier.opening(f: () -> Float): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints)
    val k = f()
    if (k >= 1f) return@layout layout(placeable.width, placeable.height) { placeable.place(0, 0) }
    val h = (placeable.height * k).roundToInt()
    layout(placeable.width, h) { placeable.placeWithLayer(0, h - placeable.height) { alpha = k * k } }
}

/** The other way round: there with chords off, making room as they come in (the bubbles of a pause the sheet plays a part in). */
internal fun Modifier.closing(f: () -> Float): Modifier = opening { 1f - f() }

/**
 * A tap on a chord shows how to play it and goes no further, so the line isn't sought to; any other tap passes on to
 * the line as always.
 */
internal fun Modifier.chordTaps(hits: () -> List<Pair<Rect, String>>, slop: Float, onChord: (String) -> Unit): Modifier =
    pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            val hit = hits().firstOrNull { (r, _) -> r.inflate(slop).contains(down.position) } ?: return@awaitEachGesture
            val up = waitForUpOrCancellation() ?: return@awaitEachGesture
            up.consume()
            onChord(hit.second)
        }
    }

/** One chord to draw: its measured name and where its letter is (x) on which row of text (rowTop, top of that row). */
internal class ChordMark(val name: String, val x: Float, val rowTop: Float, val text: TextLayoutResult)

/**
 * Draws [marks] in the room above their rows: a chord that would overlap the one before it on the same row moves right,
 * the words never do; the same chord right after itself is drawn once, and none runs past [edge]. While the room opens
 * ([k] below 1) the chords come down into it and fade in. Returns where each one is, for taps.
 */
internal fun DrawScope.drawChordMarks(
    marks: List<ChordMark>, k: Float, roomFull: Float, gap: Float, color: Color, fade: Float = 1f, edge: Float = size.width,
): List<Pair<Rect, String>> {
    if (k <= 0f || marks.isEmpty() || fade <= 0f) return emptyList()
    // The same chord right after itself shows once (Mark, 2026-12-26: "1 keer is goed").
    val hidden = repeated(marks.map { it.name })
    val shown = marks.filterIndexed { i, _ -> !hidden[i] }
    val xs = FloatArray(shown.size)
    var lastRow = Float.NaN
    var right = Float.NEGATIVE_INFINITY
    shown.forEachIndexed { n, m ->
        if (m.rowTop != lastRow) { lastRow = m.rowTop; right = Float.NEGATIVE_INFINITY }
        xs[n] = maxOf(m.x, right + gap)
        right = xs[n] + m.text.size.width
    }
    // Never over the right edge: a chord that doesn't fit moves left to the edge, and one before it only as far as they
    // would otherwise overlap (Mark, 2026-12-26: "de am wordt daar afgekapt").
    var limit = edge
    var row = Float.NaN
    for (n in shown.indices.reversed()) {
        val m = shown[n]
        if (m.rowTop != row) { row = m.rowTop; limit = edge }
        if (xs[n] + m.text.size.width > limit) xs[n] = maxOf(0f, limit - m.text.size.width)
        limit = xs[n] - gap
    }
    val hits = ArrayList<Pair<Rect, String>>(shown.size)
    shown.forEachIndexed { n, m ->
        val x = xs[n]
        // In the upper part of the room, so there is air between a chord and its word.
        val y = m.rowTop + roomFull * k - roomFull + (roomFull - m.text.size.height) * 0.3f
        drawText(m.text, color = color, topLeft = Offset(x, y), alpha = k * k * fade)
        hits += Rect(x, y, x + m.text.size.width, y + m.text.size.height) to m.name
    }
    return hits
}

/**
 * Chord names that change (transpose, capo, simplify) fade from the old to the new where they stand, in 240 ms, instead of
 * switching at once. Read [current], [previous] and [progress] only while drawing.
 */
@androidx.compose.runtime.Stable
internal class ChordFade(initial: List<ChordLyrics.Placed>) {
    var current by androidx.compose.runtime.mutableStateOf(initial)
    var previous by androidx.compose.runtime.mutableStateOf(emptyList<ChordLyrics.Placed>())
    val progress = androidx.compose.animation.core.Animatable(1f)
}

@Composable
internal fun rememberChordFade(chords: List<ChordLyrics.Placed>): ChordFade {
    val fade = remember { ChordFade(chords) }
    LaunchedEffect(chords) {
        if (fade.current == chords) return@LaunchedEffect
        fade.previous = if (fade.current.isEmpty() || chords.isEmpty()) emptyList() else fade.current
        fade.current = chords
        fade.progress.snapTo(if (fade.previous.isEmpty()) 1f else 0f)
        fade.progress.animateTo(1f, tween(240))
        fade.previous = emptyList()
    }
    return fade
}

/** The marks of a line laid out as one text: each chord over its letter, on the row of text that letter is on. */
internal fun chordMarksFor(
    layout: TextLayoutResult,
    chords: List<ChordLyrics.Placed>,
    measurer: TextMeasurer,
    style: TextStyle,
    gap: Float,
): List<ChordMark> {
    val length = layout.layoutInput.text.length
    if (length == 0) return emptyList()
    return chords.map { c ->
        val at = c.at.coerceIn(0, length)
        val line = layout.getLineForOffset(at.coerceAtMost(length - 1))
        val x = if (at >= length) layout.getLineRight(line) + gap else layout.getHorizontalPosition(at, true)
        ChordMark(c.chord, x, layout.getLineTop(line), measurer.measure(c.chord, style))
    }
}

/** The text a lyric line's chords are placed on: the words as shown, timed words joined by single spaces. */
internal fun chordLineText(clusters: List<LyricClusterText>?, sanitizedLine: String): String =
    clusters?.takeIf { it.isNotEmpty() }?.joinToString(" ") { it.text } ?: sanitizedLine

/** A row of the sheet the lyrics don't have (a part name, chords alone, tab, words with chords), opening with the chords. */
@Composable
internal fun ChordExtraRow(
    line: ChordLine,
    textColor: Color,
    chordColor: Color,
    lyricStyle: TextStyle,
    unfold: () -> Float,
    onChord: (String) -> Unit,
    modifier: Modifier = Modifier,
    align: Alignment.Horizontal = Alignment.Start,
) {
    Box(modifier.opening(unfold)) {
        ChordSheetRow(line, textColor, chordColor, lyricStyle, onChord, align = align)
    }
}

/** One row of a chord sheet: words with their chords over them, chords alone, a part name or tab. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ChordSheetRow(
    line: ChordLine,
    textColor: Color,
    chordColor: Color,
    lyricStyle: TextStyle,
    onChord: (String) -> Unit,
    modifier: Modifier = Modifier,
    align: Alignment.Horizontal = Alignment.Start,
    /** The sheet as written, every chord shown: the editor and the old versions. */
    asWritten: Boolean = false,
) {
    val chordStyle = chordOverStyle(lyricStyle)
    // The same chord right after itself shows once (Mark, 2026-12-26: "1 keer is goed").
    val repeated = if (asWritten) List(line.parts.size) { false } else line.repeated
    val boxAlign = when (align) {
        Alignment.CenterHorizontally -> Alignment.TopCenter
        Alignment.End -> Alignment.TopEnd
        else -> Alignment.TopStart
    }
    when (line.kind) {
        ChordKind.Section -> Box(modifier.fillMaxWidth(), contentAlignment = boxAlign) { Text(
            text = line.text,
            modifier = Modifier.padding(top = 10.dp, bottom = 4.dp),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = textColor.copy(alpha = textColor.alpha * 0.8f),
        ) }
        ChordKind.Blank -> Spacer(modifier.height(4.dp))
        // Tab as a staff in the app's look; text without string lines ("e|---") keeps the even cells.
        ChordKind.Tab -> {
            val staff = remember(line.text) { com.lostf1sh.pixelplayeross.data.chords.TabStaff.parse(line.text) }
            if (staff != null) TabStaffView(staff, textColor, lyricStyle.fontFamily, modifier.padding(top = 4.dp, bottom = 12.dp))
            else TabBlock(line.text, textColor, modifier.padding(vertical = 6.dp))
        }
        ChordKind.Chords -> FlowRow(
            modifier = modifier.fillMaxWidth().padding(vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp, align),
        ) {
            line.parts.forEachIndexed { i, part ->
                part.chord?.takeUnless { repeated[i] }?.let { name ->
                    androidx.compose.animation.Crossfade(name, Modifier.align(Alignment.Bottom), animationSpec = tween(240), label = "chordName") { shown ->
                        Text(shown, Modifier.clickable { onChord(shown) }, style = chordStyle, color = chordColor)
                    }
                }
                // Mod: repeats and bar lines don't show as words: the repeat comes small after the last chord (as in the
                // companion app; Mark: "x2" stood big on a line of its own).
                part.text.trim().takeIf { it.isNotEmpty() && !ChordLine.onlyMarks(it) }?.let {
                    Text(it, Modifier.align(Alignment.Bottom), style = chordStyle, color = textColor)
                }
            }
            line.repeat?.let { times ->
                Text(
                    times,
                    Modifier.align(Alignment.Bottom).padding(bottom = 1.dp),
                    style = chordStyle.copy(fontSize = chordStyle.fontSize * 0.72f),
                    color = textColor.copy(alpha = textColor.alpha * 0.75f),
                )
            }
        }
        ChordKind.Words -> {
            val hasChords = line.chords.isNotEmpty()
            FlowRow(
                modifier = modifier.fillMaxWidth().padding(vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp, align),
            ) {
                // A repeated chord leaves its word cut where it falls, with no name over it, so the words stand where they
                // stood with Simplify off.
                chordWords(line.parts.mapIndexed { i, p -> if (repeated[i]) p.copy(chord = "") else p }).forEach { word ->
                    Row {
                        word.forEach { piece ->
                            Column {
                                if (hasChords) androidx.compose.animation.Crossfade(piece.chord, animationSpec = tween(240), label = "chordName") { chord ->
                                    val shown = chord?.takeIf { it.isNotEmpty() }
                                    Text(
                                        text = shown ?: " ",
                                        modifier = (shown?.let { name -> Modifier.clickable { onChord(name) } } ?: Modifier)
                                            .padding(end = if (shown != null) 6.dp else 0.dp, bottom = 2.dp),
                                        style = chordStyle,
                                        color = chordColor,
                                        softWrap = false,
                                    )
                                }
                                Text(piece.text, style = lyricStyle, color = textColor, softWrap = false)
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * The chord sheet on its own, for a song whose lyrics aren't synced or don't follow the sheet. With a timed sheet the row
 * played now lights up and is followed.
 */
@Composable
internal fun ChordSheetList(
    timeline: ChordTimeline,
    positionProvider: () -> Long,
    lyricStyle: TextStyle,
    textColor: Color,
    dimColor: Color,
    playingColor: Color,
    allGreen: Boolean,
    onChord: (String) -> Unit,
    onSeek: (Long) -> Unit,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    val list = rememberLazyListState()
    val at by remember(timeline) { derivedStateOf { if (timeline.synced) timeline.index(positionProvider()) else -1 } }
    LaunchedEffect(at) {
        if (at >= 0) list.animateScrollToItem((at - 2).coerceAtLeast(0))
    }
    LazyColumn(modifier = modifier.fillMaxSize(), state = list, contentPadding = contentPadding) {
        itemsIndexed(timeline.rows) { i, row ->
            val now = !timeline.synced || i == at
            val text by animateColorAsState(if (now) textColor else dimColor, tween(160), label = "chordSheetText")
            val chord by animateColorAsState(
                when {
                    timeline.synced && i == at -> playingColor
                    allGreen -> playingColor.copy(alpha = 0.8f)
                    else -> text
                },
                tween(160),
                label = "chordSheetChord",
            )
            val time = row.ms
            ChordSheetRow(
                line = row.line,
                textColor = text,
                chordColor = chord,
                lyricStyle = lyricStyle,
                onChord = onChord,
                modifier = if (time != null && timeline.synced) Modifier.clickable { onSeek(time) } else Modifier,
            )
        }
    }
}

/**
 * Tab, drawn in cells of one width so every dash, fret and bar line stands under the one above it, whatever the phone's
 * monospace font really is. Sized to fit the width, between readable and comfortable.
 */
@Composable
internal fun TabBlock(text: String, color: Color, modifier: Modifier = Modifier) {
    val measurer = rememberTextMeasurer(cacheSize = 64)
    val density = LocalDensity.current
    val lines = remember(text) { text.split('\n').map { it.trimEnd() } }
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val width = constraints.maxWidth.toFloat()
        val base = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 10.sp)
        val cell10 = remember(measurer) { "0-|8Mme".maxOf { measurer.measure(it.toString(), base).size.width.toFloat() } }
        val longest = (lines.maxOfOrNull { it.length } ?: 1).coerceAtLeast(1)
        val size = (10f * width / (cell10 * longest)).coerceIn(6.5f, 12f)
        val style = base.copy(fontSize = size.sp)
        val cell = cell10 * size / 10f
        val lineH = with(density) { (size * 1.3f).sp.toPx() }
        Canvas(Modifier.fillMaxWidth().height(with(density) { (lines.size * lineH).toDp() })) {
            lines.forEachIndexed { l, line ->
                line.forEachIndexed { c, ch ->
                    if (ch == ' ') return@forEachIndexed
                    val t = measurer.measure(ch.toString(), style)
                    drawText(t, color = color, topLeft = Offset(c * cell + (cell - t.size.width) / 2f, l * lineH + (lineH - t.size.height) / 2f))
                }
            }
        }
    }
}

private fun signed(n: Int) = if (n > 0) "+$n" else "$n"

/**
 * Transpose and capo for the song's chords: two pills at the top of the lyrics, under the song, each with a minus and a
 * plus around what it is now. Each keeps the width of its widest state, so nothing jumps while stepping.
 */
@Composable
internal fun ChordPills(
    shift: Int,
    capo: Int,
    onShift: (Int) -> Unit,
    onCapo: (Int) -> Unit,
    containerColor: Color,
    contentColor: Color,
    modifier: Modifier = Modifier,
) {
    val transpose = stringResource(R.string.chords_transpose)
    val capoLabel = stringResource(R.string.chords_capo)
    val noCapo = stringResource(R.string.chords_no_capo)
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        ChordPill(
            label = transpose,
            value = if (shift == 0) null else signed(shift),
            widest = (-11..11).map { transpose to (if (it == 0) null else signed(it)) },
            canLower = shift > -11,
            canRaise = shift < 11,
            onLower = { onShift(shift - 1) },
            onRaise = { onShift(shift + 1) },
            containerColor = containerColor,
            contentColor = contentColor,
        )
        ChordPill(
            label = if (capo == 0) noCapo else capoLabel,
            value = if (capo == 0) null else "$capo",
            widest = listOf(noCapo to null) + (1..11).map { capoLabel to "$it" },
            canLower = capo > 0,
            canRaise = capo < 11,
            onLower = { onCapo(capo - 1) },
            onRaise = { onCapo(capo + 1) },
            containerColor = containerColor,
            contentColor = contentColor,
        )
    }
}

/** Mod: the capo the chords are written for, as the pill over the lyrics (Edit chords, as in the companion app). */
@Composable
internal fun ChordCapoPill(capo: Int, onCapo: (Int) -> Unit, containerColor: Color, contentColor: Color) {
    val capoLabel = stringResource(R.string.chords_capo)
    val noCapo = stringResource(R.string.chords_no_capo)
    ChordPill(
        label = if (capo == 0) noCapo else capoLabel,
        value = if (capo == 0) null else "$capo",
        widest = listOf(noCapo to null) + (1..11).map { capoLabel to "$it" },
        canLower = capo > 0,
        canRaise = capo < 11,
        onLower = { onCapo(capo - 1) },
        onRaise = { onCapo(capo + 1) },
        containerColor = containerColor,
        contentColor = contentColor,
    )
}

@Composable
private fun ChordPill(
    label: String,
    value: String?,
    widest: List<Pair<String, String?>>,
    canLower: Boolean,
    canRaise: Boolean,
    onLower: () -> Unit,
    onRaise: () -> Unit,
    containerColor: Color,
    contentColor: Color,
) {
    val text: @Composable () -> Unit = {
        Box(contentAlignment = Alignment.Center) {
            // Unseen copies of every text it can show hold the widest width; the one shown sits in the middle of it.
            widest.forEach { (l, v) -> ChordPillText(l, v, contentColor, Modifier.graphicsLayer { alpha = 0f }) }
            ChordPillText(label, value, contentColor)
        }
    }
    // One pill, with a light minus and plus loose at its ends, as the Spotify-like app has them.
    Row(
            modifier = Modifier.height(40.dp).background(containerColor, CircleShape),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ChordPillIcon(Icons.Rounded.Remove, stringResource(R.string.chords_lower), canLower, contentColor, onLower)
            text()
            ChordPillIcon(Icons.Rounded.Add, stringResource(R.string.chords_raise), canRaise, contentColor, onRaise)
        }
}

@Composable
private fun ChordPillText(label: String, value: String?, color: Color, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = color, maxLines = 1)
        if (value != null) Text(
            text = value,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = color,
            maxLines = 1,
            modifier = Modifier.padding(start = 6.dp),
        )
    }
}

/** A light minus or plus at the end of a pill: just the sign, with a round ripple and room enough to tap. */
@Composable
private fun ChordPillIcon(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    description: String,
    enabled: Boolean,
    color: Color,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(40.dp)
            .clip(CircleShape)
            .clickable(enabled = enabled, onClickLabel = description, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = description, tint = color.copy(alpha = if (enabled) 1f else 0.38f), modifier = Modifier.size(18.dp))
    }
}

/** How to play a chord: its diagram, with arrows through the ways of playing it; the one picked is remembered. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ChordCardSheet(
    name: String,
    variant: Int,
    onVariant: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val shapes = remember(name) { ChordShapes.voicings(name) }
    val index = variant.coerceIn(0, maxOf(0, shapes.size - 1))
    val sheetState = rememberModalSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        modifier = Modifier.closeOnShortPull(sheetState, onDismiss),
        dragHandle = { BottomSheetDefaults.DragHandle() },
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(start = 24.dp, end = 24.dp, bottom = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = name,
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.height(12.dp))
            if (shapes.isEmpty()) {
                Text(
                    text = stringResource(R.string.chords_no_diagram),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 60.dp),
                )
            } else {
                ChordDiagram(
                    voicing = shapes[index],
                    modifier = Modifier.size(180.dp, 210.dp),
                    lineColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    dotColor = MaterialTheme.colorScheme.primary,
                    labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier.padding(top = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    FilledTonalIconButton(
                        onClick = { onVariant(index - 1) },
                        enabled = index > 0,
                        colors = IconButtonDefaults.filledTonalIconButtonColors(),
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, contentDescription = stringResource(R.string.chords_previous_shape))
                    }
                    Text(
                        text = stringResource(R.string.chords_shape_of, index + 1, shapes.size),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.width(88.dp),
                    )
                    FilledTonalIconButton(
                        onClick = { onVariant(index + 1) },
                        enabled = index < shapes.size - 1,
                        colors = IconButtonDefaults.filledTonalIconButtonColors(),
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = stringResource(R.string.chords_next_shape))
                    }
                }
            }
        }
    }
}

/**
 * Six strings and five frets, low E on the left: dots where the fingers go, a bar for a barre, x over a string that is
 * not played and o over an open one. Up the neck the starting fret stands beside it.
 */
@Composable
internal fun ChordDiagram(voicing: Voicing, modifier: Modifier, lineColor: Color, dotColor: Color, labelColor: Color) {
    val measurer = rememberTextMeasurer()
    Canvas(modifier) {
        val start = voicing.startFret
        val left = 30.dp.toPx(); val right = 14.dp.toPx(); val top = 30.dp.toPx(); val bottom = 8.dp.toPx()
        val width = size.width - left - right; val height = size.height - top - bottom
        val gap = width / 5; val row = height / 5
        val line = lineColor.copy(alpha = 0.6f)
        val thin = 1.dp.toPx()
        for (s in 0..5) drawLine(line, Offset(left + s * gap, top), Offset(left + s * gap, top + height), thin)
        for (f in 0..5) drawLine(line, Offset(left, top + f * row), Offset(left + width, top + f * row), if (f == 0 && start == 1) 4.dp.toPx() else thin)
        val label = TextStyle(color = labelColor, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        if (start > 1) {
            val t = measurer.measure("$start", label)
            drawText(t, topLeft = Offset(left - 10.dp.toPx() - t.size.width, top + row / 2 - t.size.height / 2))
        }
        val dot = row * 0.62f
        voicing.barre?.let { (from, to, fret) ->
            val y = top + (fret - start + 0.5f) * row
            drawRoundRect(dotColor, Offset(left + from * gap - dot / 2, y - dot / 2), Size((to - from) * gap + dot, dot), CornerRadius(dot / 2))
        }
        voicing.frets.forEachIndexed { s, fret ->
            val x = left + s * gap
            when {
                fret == null -> {
                    val t = measurer.measure("×", label.copy(fontSize = 15.sp))
                    drawText(t, topLeft = Offset(x - t.size.width / 2, top - 15.dp.toPx() - t.size.height / 2))
                }
                fret == 0 -> drawCircle(labelColor, 5.dp.toPx(), Offset(x, top - 15.dp.toPx()), style = Stroke(1.6.dp.toPx()))
                voicing.barre?.let { (from, to, f) -> fret == f && s in from..to } == true -> Unit
                else -> drawCircle(dotColor, dot / 2, Offset(x, top + (fret - start + 0.5f) * row))
            }
        }
    }
}

/** A tap slop around a chord, so a small name is easy to hit. */
internal val ChordTapSlop: Dp = 8.dp
