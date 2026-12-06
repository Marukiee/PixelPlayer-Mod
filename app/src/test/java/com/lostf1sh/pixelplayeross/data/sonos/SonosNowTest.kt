package com.lostf1sh.pixelplayeross.data.sonos

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What another app plays on a speaker, read from its answers. Made-up songs. Mod: from the companion app (8e62e2d). */
class SonosNowTest {
    private fun meta(title: String, artist: String = "", album: String = "", art: String = "", stream: String = "") =
        "<DIDL-Lite xmlns:dc=\"http://purl.org/dc/elements/1.1/\" xmlns:upnp=\"urn:schemas-upnp-org:metadata-1-0/upnp/\" " +
            "xmlns:r=\"urn:schemas-rinconnetworks-com:metadata-1-0/\"><item id=\"-1\" parentID=\"-1\"><res protocolInfo=\"x\">x</res>" +
            (if (stream.isNotEmpty()) "<r:streamContent>$stream</r:streamContent>" else "") +
            "<dc:title>$title</dc:title><upnp:class>object.item.audioItem.musicTrack</upnp:class>" +
            (if (artist.isNotEmpty()) "<dc:creator>$artist</dc:creator>" else "") +
            (if (album.isNotEmpty()) "<upnp:album>$album</upnp:album>" else "") +
            (if (art.isNotEmpty()) "<upnp:albumArtURI>$art</upnp:albumArtURI>" else "") + "</item></DIDL-Lite>"

    @Test fun aSongFromTheSonosQueue() {
        val now = SpeakerNow.parse(
            mapOf("CurrentTransportState" to "PLAYING"),
            mapOf("TrackMetaData" to meta("Night Signal", "Kestrel Bay", "Harbour Lights", "/getaa?s=1&amp;u=x"), "TrackDuration" to "0:03:21", "RelTime" to "0:01:05", "TrackURI" to "x-file-cifs://nas/a.flac"),
            mapOf("CurrentURI" to "x-rincon-queue:RINCON_1#0"), "10.0.0.5:1400",
        )!!
        assertEquals(SpeakerNow.State.Playing, now.state)
        assertEquals(SpeakerNow.Source.Queue, now.source)
        assertEquals("Night Signal", now.title)
        assertEquals("Kestrel Bay", now.artist)
        assertEquals("Harbour Lights", now.album)
        assertEquals("http://10.0.0.5:1400/getaa?s=1&u=x", now.art)
        assertEquals(201_000L, now.durationMs)
        assertEquals(65_000L, now.positionMs)
        assertEquals("Night Signal · Kestrel Bay", now.line("Sonos queue", "Paused"))
    }

    @Test fun pausedSpotifyAndTheRadio() {
        val paused = SpeakerNow.parse(mapOf("CurrentTransportState" to "PAUSED_PLAYBACK"), mapOf("TrackMetaData" to meta("Copper Moon", "Ruby Ash")),
            mapOf("CurrentURI" to "x-sonos-vli:RINCON_1:2,spotify:abc"), "h")!!
        assertEquals(SpeakerNow.Source.Spotify, paused.source)
        assertEquals("Paused · Copper Moon", paused.line("Spotify", "Paused"))
        // The station in the title, the song in streamContent as "Artist - Title".
        val radio = SpeakerNow.parse(mapOf("CurrentTransportState" to "PLAYING"), mapOf("TrackMetaData" to meta("Station Nine", stream = "Ruby Ash - Copper Moon")),
            mapOf("CurrentURI" to "x-sonosapi-stream:s123?sid=254"), "h")!!
        assertEquals(SpeakerNow.Source.Radio, radio.source)
        assertEquals("Copper Moon", radio.title)
        assertEquals("Ruby Ash", radio.artist)
    }

    @Test fun theTvHasNoSongAndAStoppedSpeakerIsIdle() {
        val tv = SpeakerNow.parse(mapOf("CurrentTransportState" to "PLAYING"), mapOf("TrackMetaData" to "NOT_IMPLEMENTED"), mapOf("CurrentURI" to "x-sonos-htastream:RINCON_1:spdif"), "h")!!
        assertEquals("TV", tv.line("TV", "Paused"))
        assertTrue(tv.hasContent)
        val idle = SpeakerNow.parse(mapOf("CurrentTransportState" to "STOPPED"), emptyMap(), emptyMap(), "h")!!
        assertFalse(idle.hasContent)
        assertNull(SpeakerNow.parse(emptyMap(), emptyMap(), emptyMap(), "h"))
    }

    @Test fun escapedTitlesAndOddCovers() {
        val now = SpeakerNow.parse(mapOf("CurrentTransportState" to "PLAYING"), mapOf("TrackMetaData" to meta("Salt &amp; Smoke", art = "ftp://x/y.jpg")), emptyMap(), "h")!!
        assertEquals("Salt & Smoke", now.title)
        assertNull(now.art)
    }

    @Test fun theSpeakersOwnQueue() {
        // A Browse of Q:0 as a speaker answers it (the Result unescaped once): made-up songs, one cover as a path on the speaker.
        fun item(n: Int, title: String, artist: String, art: String) =
            "<item id=\"Q:0/$n\" parentID=\"Q:0\" restricted=\"true\"><res protocolInfo=\"http-get:*:audio/flac:*\" duration=\"0:03:0$n\">" +
                "http://nas.example/rest/stream?id=$n&amp;c=x</res><upnp:albumArtURI>$art</upnp:albumArtURI><dc:title>$title</dc:title>" +
                "<upnp:class>object.item.audioItem.musicTrack</upnp:class><dc:creator>$artist</dc:creator><upnp:album>Harbour Lights</upnp:album></item>"
        val xml = "<DIDL-Lite xmlns:dc=\"http://purl.org/dc/elements/1.1/\">" +
            item(1, "Night Signal", "Kestrel Bay", "/getaa?u=1") + item(2, "Salt &amp; Smoke", "Ruby Ash", "https://img.example/2.jpg") + "</DIDL-Lite>"
        val queue = SpeakerNow.queueItems(xml, "10.0.0.5:1400")
        assertEquals(2, queue.size)
        assertEquals("Night Signal", queue[0].title)
        assertEquals("Kestrel Bay", queue[0].artist)
        assertEquals("Harbour Lights", queue[0].album)
        assertEquals("http://10.0.0.5:1400/getaa?u=1", queue[0].art)
        assertEquals(181_000L, queue[0].durationMs)
        assertEquals("http://nas.example/rest/stream?id=1&c=x", queue[0].uri)
        assertEquals("Salt & Smoke", queue[1].title)
        assertTrue(SpeakerNow.queueItems("", "h").isEmpty())
        // Where the song is in that queue comes with the position, counted from 1.
        val now = SpeakerNow.parse(mapOf("CurrentTransportState" to "PLAYING"), mapOf("Track" to "2", "TrackMetaData" to meta("Salt &amp; Smoke")),
            mapOf("CurrentURI" to "x-rincon-queue:RINCON_1#0"), "h")!!
        assertEquals(2, now.trackNumber)
        assertEquals(SpeakerNow.Source.Queue, now.source)
    }

    @Test fun aSongInTheSpeakersQueueIsTheOneThePhoneSent() {
        val sent = "http://nas.example/rest/stream?u=x&t=y&s=z&id=abc123&f=json"
        // Another order of the options, or another login: the same Navidrome song.
        assertTrue(SonosController.sameTrack(sent, "http://nas.example/rest/stream?id=abc123&u=q"))
        assertFalse(SonosController.sameTrack(sent, "http://nas.example/rest/stream?id=def456&u=x"))
        // The same song from the same server, sent by another app (its own salt and name): not ours.
        val mine = "http://nas.example/rest/stream?u=m&t=1&s=salt1&c=PixelPlayer&id=abc123"
        assertTrue(SonosController.sameTrack(mine, "http://nas.example/rest/stream?u=m&amp;t=1&amp;s=salt1&amp;c=PixelPlayer&amp;id=abc123"))
        assertFalse(SonosController.sameTrack(mine, "http://nas.example/rest/stream?u=m&t=9&s=salt9&c=SpotCopy&id=abc123"))
        // The speaker wraps a Spotify song in its own prefix and options.
        assertTrue(SonosController.sameTrack("spotify%3atrack%3a7made7up7", "x-sonos-spotify:spotify%3atrack%3a7made7up7?sid=9&flags=8224"))
        assertFalse(SonosController.sameTrack("spotify%3atrack%3a7made7up7", "x-sonos-spotify:spotify%3atrack%3a8other8?sid=9"))
    }
}
