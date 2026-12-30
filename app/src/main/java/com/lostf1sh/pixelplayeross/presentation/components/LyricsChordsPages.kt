package com.lostf1sh.pixelplayeross.presentation.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.lostf1sh.pixelplayeross.R
import com.lostf1sh.pixelplayeross.data.chords.ChordFolder
import com.lostf1sh.pixelplayeross.data.chords.ChordPro
import com.lostf1sh.pixelplayeross.data.chords.ChordText
import com.lostf1sh.pixelplayeross.data.chords.ChordTimeline
import com.lostf1sh.pixelplayeross.data.chords.ChordVersions
import com.lostf1sh.pixelplayeross.data.chords.Words
import com.lostf1sh.pixelplayeross.data.model.Song
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Mod: add or edit a song's chords over everything: paste a sheet from Ultimate Guitar (or ChordPro), see it turned into
 * chords under it and how well it follows the lyrics, then save. Chords that were removed can come back from their history.
 */
@Composable
internal fun ChordEditorPage(
    song: Song,
    startText: String,
    isNew: Boolean,
    lyricsWords: Words?,
    hasHistory: suspend () -> Boolean,
    onShowHistory: () -> Unit,
    onSave: (com.lostf1sh.pixelplayeross.data.chords.ChordSheet) -> Unit,
    onClose: () -> Unit,
) {
    var text by remember { mutableStateOf(startText) }
    val sheet = remember(text) { ChordText.sheet(text) }
    val timeline = remember(sheet, lyricsWords) { ChordTimeline.make(sheet, lyricsWords, song.duration) }
    val earlier by produceState(false, song.id) { value = isNew && withContext(Dispatchers.IO) { hasHistory() } }
    FullScreenPage(onClose = onClose) {
        PageBar(
            title = stringResource(if (isNew) R.string.chords_add else R.string.chords_edit),
            subtitle = song.title,
            closeIcon = true,
            onClose = onClose,
        ) {
            Button(onClick = { onSave(sheet); onClose() }, enabled = !sheet.isEmpty) {
                Text(stringResource(R.string.chords_save))
            }
        }
        Column(
            Modifier
                .padding(horizontal = 16.dp)
                .weight(1f)
                .imePadding()
        ) {
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(R.string.chords_paste_hint),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                if (earlier) OutlinedButton(onClick = { onClose(); onShowHistory() }) {
                    Text(stringResource(R.string.chords_earlier_versions))
                }
            }
            Box(
                Modifier
                    .fillMaxWidth()
                    .weight(0.9f)
                    .clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                    .padding(12.dp)
            ) {
                BasicTextField(
                    value = text,
                    onValueChange = { text = it },
                    modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                    textStyle = TextStyle(
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = 12.sp,
                        fontFamily = FontFamily.Monospace,
                        lineHeight = 16.sp,
                    ),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                )
                if (text.isEmpty()) Text(
                    text = stringResource(R.string.chords_paste_placeholder),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Row(Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                val follows = timeline.synced && timeline.matched > 0
                Box(
                    Modifier
                        .size(20.dp)
                        .clip(CircleShape)
                        .background(if (follows) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.Check, null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(14.dp))
                }
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = when {
                            sheet.isEmpty -> stringResource(R.string.chords_preview)
                            follows -> stringResource(R.string.chords_follows, timeline.matched, timeline.sung)
                            timeline.sung > 0 -> stringResource(R.string.chords_follows_little, timeline.matched, timeline.sung)
                            else -> stringResource(R.string.chords_no_synced)
                        },
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    if (!sheet.isEmpty) Text(
                        text = listOfNotNull(
                            pluralStringResource(R.plurals.chords_count, sheet.chords.size, sheet.chords.size),
                            if (sheet.capo > 0) stringResource(R.string.chords_capo_at, sheet.capo) else null,
                            sheet.key?.let { stringResource(R.string.chords_key, it) },
                        ).joinToString(" • "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                // Mod: the capo the chords are written for, set in the text itself so Save keeps it (Mark, 2026-12-02,
                // as in the companion app). The same pill as over the lyrics.
                if (!sheet.isEmpty) ChordCapoPill(
                    capo = sheet.capo,
                    onCapo = { text = ChordText.settingCapo(it.coerceIn(0, 11), text) },
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                )
            }
            SheetPreview(sheet = sheet, modifier = Modifier.weight(1.1f))
        }
    }
}

/** A song's older chords, newest first; open one to see it, and put it back. */
@Composable
internal fun ChordHistoryPage(
    song: Song,
    loadVersions: suspend () -> List<ChordFolder.Item>,
    readVersion: suspend (ChordFolder.Item) -> String?,
    onRestore: (ChordFolder.Item) -> Unit,
    onClose: () -> Unit,
) {
    val versions by produceState<List<ChordFolder.Item>?>(null, song.id) { value = withContext(Dispatchers.IO) { loadVersions() } }
    var picked by remember { mutableStateOf<ChordFolder.Item?>(null) }
    val text by produceState<String?>(null, picked) { value = picked?.let { p -> withContext(Dispatchers.IO) { readVersion(p) } } }
    val back = { if (picked != null) picked = null else onClose() }
    FullScreenPage(onClose = back) {
        val p = picked
        PageBar(
            title = stringResource(R.string.chords_history),
            subtitle = p?.let { versionDay(it.name) + ", " + versionTime(it.name) } ?: song.title,
            closeIcon = p == null,
            onClose = back,
        ) {
            if (p != null) Button(onClick = { onRestore(p); onClose() }) { Text(stringResource(R.string.chords_restore)) }
        }
        if (p == null) {
            val list = versions
            if (list != null) Text(
                text = pluralStringResource(R.plurals.chords_older_versions, list.size, list.size),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 16.dp, top = 8.dp, bottom = 4.dp),
            )
            LazyColumn(Modifier.weight(1f)) {
                items(list.orEmpty()) { v ->
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clickable { picked = v }
                            .padding(horizontal = 16.dp, vertical = 12.dp)
                    ) {
                        Text(versionDay(v.name), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
                        Text(versionTime(v.name), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            Text(
                text = stringResource(R.string.chords_history_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(16.dp),
            )
        } else {
            SheetPreview(
                sheet = text?.let(ChordPro::parse),
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp).weight(1f),
            )
        }
    }
}

/** A sheet as it will show, in a rounded box that scrolls. */
@Composable
private fun SheetPreview(sheet: com.lostf1sh.pixelplayeross.data.chords.ChordSheet?, modifier: Modifier = Modifier) {
    Box(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer)
    ) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 4.dp)) {
            val style = MaterialTheme.typography.bodyLarge
            sheet?.let { ChordTimeline.untimed(it).rows }.orEmpty().forEach { row ->
                ChordSheetRow(
                    line = row.line,
                    textColor = MaterialTheme.colorScheme.onSurface,
                    chordColor = MaterialTheme.colorScheme.primary,
                    lyricStyle = style,
                    onChord = {},
                    asWritten = true,
                )
            }
        }
    }
}

/** A page over everything, closed with back. */
@Composable
private fun FullScreenPage(onClose: () -> Unit, content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        BackHandler(onBack = onClose)
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding(), content = content)
        }
    }
}

/** The page's top: close (or back), its title over the song, and its action at the end. */
@Composable
private fun PageBar(
    title: String,
    subtitle: String,
    closeIcon: Boolean,
    onClose: () -> Unit,
    action: @Composable () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().height(64.dp).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        IconButton(onClick = onClose) {
            Icon(
                imageVector = if (closeIcon) Icons.Rounded.Close else Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = stringResource(if (closeIcon) R.string.chords_close else R.string.chords_back),
            )
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface, maxLines = 1)
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
        Box(Modifier.padding(end = 8.dp)) { action() }
    }
}

/** "Today", "Yesterday" or the date, for a version's name. */
@Composable
private fun versionDay(name: String): String {
    val ms = ChordVersions.date(name) ?: return name
    val day = java.util.Calendar.getInstance().apply { timeInMillis = ms }
    val now = java.util.Calendar.getInstance()
    fun same(a: java.util.Calendar, b: java.util.Calendar) =
        a.get(java.util.Calendar.YEAR) == b.get(java.util.Calendar.YEAR) &&
            a.get(java.util.Calendar.DAY_OF_YEAR) == b.get(java.util.Calendar.DAY_OF_YEAR)
    if (same(day, now)) return stringResource(R.string.chords_today)
    if (same(day, (now.clone() as java.util.Calendar).apply { add(java.util.Calendar.DAY_OF_YEAR, -1) })) {
        return stringResource(R.string.chords_yesterday)
    }
    return java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM).format(java.util.Date(ms))
}

private fun versionTime(name: String): String =
    ChordVersions.date(name)?.let { java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.getDefault()).format(java.util.Date(it)) }.orEmpty()
