package com.lostf1sh.pixelplayeross.presentation.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lostf1sh.pixelplayeross.R
import com.lostf1sh.pixelplayeross.data.jam.asJamResult
import com.lostf1sh.pixelplayeross.data.remote.RemoteTrack
import com.lostf1sh.pixelplayeross.presentation.components.subcomps.EnhancedSongListItem
import com.lostf1sh.pixelplayeross.presentation.viewmodel.JamViewModel
import kotlinx.coroutines.delay

/**
 * Mod: in someone's Jam, search also looks in the host's music (as SpotCopy's guest does), asked over the Jam's line. A
 * song tapped or swiped goes into the Jam; your own results below go in too, the host looking them up. Nothing shows
 * while this phone is in no Jam.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun JamSearchSection(query: String, modifier: Modifier = Modifier, jam: JamViewModel = hiltViewModel()) {
    val state by jam.state.collectAsStateWithLifecycle()
    val host = state.hostName ?: return
    val cleaned = query.trim()
    if (cleaned.isEmpty()) return
    val covers by jam.covers.collectAsStateWithLifecycle()
    // The answer for a query: null songs when the host did not answer.
    var found by remember { mutableStateOf<Pair<String, List<RemoteTrack>?>?>(null) }
    LaunchedEffect(cleaned) {
        delay(SEARCH_WAIT_MS)
        found = cleaned to jam.searchHost(cleaned)
    }
    val current = found?.takeIf { it.first == cleaned }
    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = stringResource(R.string.jam_search_title, host),
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp, horizontal = 4.dp)
        )
        val songs = current?.second
        when {
            current == null -> Box(modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp), contentAlignment = Alignment.Center) {
                LoadingIndicator()
            }
            songs == null -> JamSearchNote(stringResource(R.string.jam_search_failed, host))
            songs.isEmpty() -> JamSearchNote(stringResource(R.string.jam_search_none, host))
            else -> songs.forEach { track ->
                Box(modifier = Modifier.padding(bottom = 12.dp)) {
                    EnhancedSongListItem(
                        song = track.asJamResult(covers),
                        isPlaying = false,
                        showMoreOptionsButton = false,
                        onSwipeToQueue = { jam.addHostSong(track.id) },
                        onMoreOptionsClick = {},
                        onClick = { jam.addHostSong(track.id) }
                    )
                }
            }
        }
    }
}

@Composable
private fun JamSearchNote(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 8.dp)
    )
}

/** Waits for the typing to stop: every new letter starts the wait again, so the host gets few questions. */
private const val SEARCH_WAIT_MS = 300L
