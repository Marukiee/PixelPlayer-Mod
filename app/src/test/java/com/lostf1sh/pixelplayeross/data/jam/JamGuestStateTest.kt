package com.lostf1sh.pixelplayeross.data.jam

import com.lostf1sh.pixelplayeross.data.remote.RemoteTrack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class JamGuestStateTest {

    private fun track(id: String, d: Long = 60_000) = RemoteTrack(id, "", "Song $id", "Artist", "Album", d)

    private fun state(index: Int = 1, control: Boolean = false, by: List<JamBy?> = listOf(null, null, JamBy("g3", "Sam"), JamBy("g4", "Me"))) =
        JamGuest.State(
            host = "Lotte", you = "g4", control = control, playing = true, positionMs = 10_000, readAt = 1_000,
            song = track("b"), queue = listOf(track("a"), track("b"), track("c"), track("c")), by = by, index = index, offset = 20
        )

    @Test
    fun `position runs on while playing and stops at the end`() {
        val s = state()
        assertEquals(10_000, s.positionAt(1_000))
        assertEquals(15_000, s.positionAt(6_000))
        assertEquals(60_000, s.positionAt(1_000_000))
        assertEquals(10_000, s.copy(playing = false).positionAt(6_000))
    }

    @Test
    fun `a guest takes out only its own additions unless it may control`() {
        val s = state()
        assertFalse(s.canRemove(1)) // what plays
        assertFalse(s.canRemove(2)) // Sam's
        assertTrue(s.canRemove(3)) // mine
        assertTrue(state(control = true).canRemove(2))
        assertFalse(state(control = true).canRemove(0)) // already played
    }

    @Test
    fun `the same song twice keeps two ids, and the player agrees with the queue on what plays`() {
        val s = state()
        val songs = s.queueSongs(emptyMap())
        assertEquals(4, songs.size)
        assertTrue(songs.all { it.isJamSong })
        assertNotEquals(songs[2].id, songs[3].id)
        assertEquals(songs[1].id, s.currentSong(emptyMap())?.id)
        assertEquals(1, s.shownIndex())
    }

    @Test
    fun `without a queue the song that plays is the only one`() {
        val s = JamGuest.State(host = "Lotte", song = track("x"))
        val songs = s.queueSongs(emptyMap())
        assertEquals(1, songs.size)
        assertEquals(s.currentSong(emptyMap())?.id, songs[0].id)
        assertEquals(0, s.shownIndex())
    }

    @Test
    fun `a song of your own travels by the end of its path and its tags`() {
        val song = com.lostf1sh.pixelplayeross.data.model.Song(
            id = "7", title = "Pine Needles", artist = "Hollow Pines", artistId = 1, album = "Cabin Lights", albumId = 2,
            path = "/storage/emulated/0/Music/Hollow Pines/Cabin Lights/04 Pine Needles.flac", contentUriString = "content://x",
            albumArtUriString = null, duration = 40_000, mimeType = null, bitrate = null, sampleRate = null
        )
        val t = song.asJamMatch()
        assertEquals("Hollow Pines/Cabin Lights/04 Pine Needles.flac", t.pathTail)
        assertEquals("", t.id)
        assertEquals(40_000, t.durationMs)
    }
}
