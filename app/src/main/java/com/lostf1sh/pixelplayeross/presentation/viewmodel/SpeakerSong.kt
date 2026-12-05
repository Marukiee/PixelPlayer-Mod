package com.lostf1sh.pixelplayeross.presentation.viewmodel

import android.content.Context
import com.lostf1sh.pixelplayeross.R
import com.lostf1sh.pixelplayeross.data.model.Song
import com.lostf1sh.pixelplayeross.data.sonos.FollowedSpeaker
import com.lostf1sh.pixelplayeross.data.sonos.SPEAKER_SONG
import com.lostf1sh.pixelplayeross.data.sonos.SpeakerNow
import kotlinx.coroutines.flow.distinctUntilChanged

/*
 * Mod: the song a followed speaker plays (Keep playing this), shown in the player like a song of the phone's own. It is
 * not in the library: nothing to like, save, share or go to, and it is never counted or scrobbled (the phone's own
 * player, which feeds those, waits paused).
 */

/** Whether a song is one a followed speaker plays. */
val Song.isSpeakerSong: Boolean get() = id.startsWith(SPEAKER_SONG)

/** Where a speaker's music comes from, in the app's language. */
fun SpeakerNow.Source.label(context: Context): String = context.getString(
    when (this) {
        SpeakerNow.Source.Queue -> R.string.sonos_source_queue
        SpeakerNow.Source.Spotify -> R.string.sonos_source_spotify
        SpeakerNow.Source.Radio -> R.string.sonos_source_radio
        SpeakerNow.Source.Tv -> R.string.sonos_source_tv
        SpeakerNow.Source.LineIn -> R.string.sonos_source_line_in
        SpeakerNow.Source.Other -> R.string.sonos_source_other
    }
)

/** The line under a room in Connect: "Title · Artist", "Paused · Title", or where the music comes from. */
fun SpeakerNow.line(context: Context): String = line(source.label(context), context.getString(R.string.sonos_now_paused))

/** The followed speaker's song as a song of the player. */
fun FollowedSpeaker.asSong(context: Context): Song = Song(
    id = songKey,
    title = now.title.ifEmpty { now.source.label(context) },
    artist = now.artist.ifEmpty { group.displayName },
    artistId = -1L,
    album = now.album,
    albumId = -1L,
    path = "",
    contentUriString = "",
    albumArtUriString = now.art,
    duration = now.durationMs,
    mimeType = null,
    bitrate = null,
    sampleRate = null,
)

/**
 * A state made of two others, worked out when read: code that reads [value] right after one of them changed sees the
 * change at once, as with the flow it stands in for (the player's state with a followed speaker on top).
 */
@OptIn(kotlinx.coroutines.ExperimentalForInheritanceCoroutinesApi::class)
internal class CombinedState<A, B, T>(
    private val a: kotlinx.coroutines.flow.StateFlow<A>,
    private val b: kotlinx.coroutines.flow.StateFlow<B>,
    private val combine: (A, B) -> T,
) : kotlinx.coroutines.flow.StateFlow<T> {
    override val value: T get() = combine(a.value, b.value)
    override val replayCache: List<T> get() = listOf(value)
    override suspend fun collect(collector: kotlinx.coroutines.flow.FlowCollector<T>): Nothing {
        kotlinx.coroutines.flow.combine(a, b, combine).distinctUntilChanged().collect(collector)
        kotlinx.coroutines.awaitCancellation()
    }
}
