package com.lostf1sh.pixelplayeross.data.jam

import android.net.Uri
import com.lostf1sh.pixelplayeross.data.model.Song
import com.lostf1sh.pixelplayeross.data.remote.RemoteTrack
import com.lostf1sh.pixelplayeross.data.sonos.SPEAKER_SONG

/*
 * Mod: the Jam this phone is a guest in, shown in the player like a followed speaker (Keep playing this). Its songs are
 * the host's: nothing to like, save, share or go to, never counted or scrobbled (the phone's own player waits paused).
 * Their ids start with [SPEAKER_SONG], so every guard for a speaker's song holds for them too, and then with "jam|", so
 * the queue's actions can tell them apart and send them over the Jam's line instead of to a speaker.
 */

/** The id of a song of the Jam this phone is a guest in. */
const val JAM_SONG = SPEAKER_SONG + "jam|"

/** Whether a song is one of the Jam this phone is a guest in. */
val Song.isJamSong: Boolean get() = id.startsWith(JAM_SONG)

/**
 * The host's queue as the player's queue. Each song keeps its id when songs come and go around it, so the queue's rows
 * follow their song: the host's id and how many times that id came before, never its place.
 */
fun JamGuest.State.queueSongs(covers: Map<String, Uri>): List<Song> {
    if (queue.isEmpty()) return listOfNotNull(currentSong(covers))
    val seen = HashMap<String, Int>()
    return queue.map { track ->
        val n = seen.merge(track.id, 1, Int::plus)!!
        track.asJamSong("${track.id}#$n", covers)
    }
}

/** The song the host plays, as the player shows it: the queue's own row for it, so both agree on which one plays. */
fun JamGuest.State.currentSong(covers: Map<String, Uri>): Song? {
    if (index in queue.indices && song != null && queue[index].id == song.id) return queueSongs(covers).getOrNull(index)
    return song?.asJamSong("now|${song.id}", covers)
}

/** Where the song that plays is in [queueSongs]. */
fun JamGuest.State.shownIndex(): Int = if (queue.isEmpty() || index !in queue.indices) 0 else index

private fun RemoteTrack.asJamSong(key: String, covers: Map<String, Uri>) = Song(
    id = JAM_SONG + key,
    title = title,
    artist = artist,
    artistId = -1L,
    album = album,
    albumId = -1L,
    path = "",
    contentUriString = "",
    albumArtUriString = covers[id]?.toString(),
    duration = durationMs,
    mimeType = null,
    bitrate = null,
    sampleRate = null,
)

/** A song of the host's music found by searching it, as a song row shows it (with the cover once it came). */
fun RemoteTrack.asJamResult(covers: Map<String, Uri>): Song = asJamSong("find|$id", covers)

/** One of this phone's songs as it travels to a host that looks it up: the end of its path and its tags. */
fun Song.asJamMatch(): RemoteTrack = RemoteTrack("", RemoteTrack.pathTail(path), title, artist, album, duration)
