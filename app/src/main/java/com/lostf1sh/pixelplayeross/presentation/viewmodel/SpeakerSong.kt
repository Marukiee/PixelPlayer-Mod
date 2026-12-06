package com.lostf1sh.pixelplayeross.presentation.viewmodel

import android.content.Context
import com.lostf1sh.pixelplayeross.R
import com.lostf1sh.pixelplayeross.data.model.Song
import com.lostf1sh.pixelplayeross.data.sonos.FollowedSpeaker
import com.lostf1sh.pixelplayeross.data.sonos.SPEAKER_SONG
import com.lostf1sh.pixelplayeross.data.sonos.SpeakerNow
import com.lostf1sh.pixelplayeross.data.sonos.SpeakerQueue
import com.lostf1sh.pixelplayeross.data.sonos.SpeakerQueueItem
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
 * The followed speaker's queue as the player's queue: its own songs, with the song it plays as [asSong] (so the queue and
 * the player agree on which one plays). Without a queue (radio, Spotify, a single stream) only the song that plays.
 */
fun FollowedSpeaker.queueSongs(queue: SpeakerQueue?, context: Context): List<Song> {
    if (queue == null || queue.items.isEmpty()) return listOf(asSong(context))
    // Each song keeps its id when songs move around it (the queue's rows follow their song, a drag or swipe stays on
    // it): its address, and how many times that address came before, never its place. Only a hash of the address, as
    // a Navidrome address holds the login and ids can end up in a log.
    val seen = HashMap<String, Int>()
    return queue.items.mapIndexed { i, item ->
        val address = item.uri.ifEmpty { listOf(item.title, item.artist, item.album).joinToString("|") }
        val n = seen.merge(address, 1, Int::plus)!!
        val key = Integer.toHexString(address.hashCode()) + "#$n|" + item.title
        if (i == queue.index) asSong(context) else item.asSong(key, group.displayName)
    }
}

/** Where the followed speaker's song is in [queueSongs]. */
fun SpeakerQueue?.shownIndex(): Int = if (this == null || items.isEmpty()) 0 else index

/** A song from a followed speaker's queue, shown in the queue; a tap plays it on the speaker. */
private fun SpeakerQueueItem.asSong(key: String, room: String): Song = Song(
    id = SPEAKER_SONG + "q|" + key,
    title = title.ifEmpty { room },
    artist = artist,
    artistId = -1L,
    album = album,
    albumId = -1L,
    path = "",
    contentUriString = "",
    albumArtUriString = art,
    duration = durationMs,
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
