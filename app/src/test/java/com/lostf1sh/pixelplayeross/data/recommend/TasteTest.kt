package com.lostf1sh.pixelplayeross.data.recommend

import com.lostf1sh.pixelplayeross.data.model.Song
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** PixelPlayer's songs under SpotCopy's rules: who a song is by, album genres, copies, and spread lists. A made-up library. */
class TasteTest {
    private var nextAlbum = 1L

    private fun songs(artist: String, genre: String, year: Int, albums: Int = 2, per: Int = 10, albumArtist: String? = artist) =
        (1..albums).flatMap { a ->
            val albumId = nextAlbum++
            (1..per).map { n ->
                song("$artist-$a-$n", artist, albumId, genre, year + a, albumArtist)
            }
        }

    private fun song(id: String, artist: String, albumId: Long, genre: String? = null, year: Int = 0, albumArtist: String? = artist, title: String = id, remote: Boolean = false) = Song(
        id = id, title = title, artist = artist, artistId = artist.hashCode().toLong(), album = "album $albumId", albumId = albumId,
        albumArtist = albumArtist, path = "/music/$id.mp3", contentUriString = "content://media/$id", albumArtUriString = null,
        duration = 200_000L, genre = genre, year = year, mimeType = "audio/mpeg", bitrate = null, sampleRate = null,
        navidromeId = if (remote) id else null,
    )

    // The complaint: a radio of a Norwegian indie band played heartland rock.
    private val library = songs("Fjord Kids", "Indie Pop", 2011) + songs("Paper Lanterns", "Indie Pop; Indie Folk", 2012) +
        songs("Neon Harbour", "Indie Rock", 2010) + songs("Cold Tram", "Indie Rock; Indie Pop", 2016) +
        songs("The Highway Men", "Heartland Rock", 1978) + songs("Night Brass", "Jazz", 1962)

    private fun artists(list: List<Song>) = list.map { Taste.artistOf(it) }

    private fun assertSpread(order: List<String>, gap: Int = 3) {
        val room = minOf(gap, order.toSet().size - 1)
        for (i in order.indices) for (j in i + 1..minOf(i + room, order.lastIndex)) {
            assertTrue("same artist at $i and $j: $order", order[i] != order[j])
        }
    }

    @Test fun radioOfAnIndieSongHasNoHeartlandRockOrJazz() {
        val lib = Taste.library(library)
        val seed = library.first { it.id == "Fjord Kids-1-3" }
        val radio = Taste.radio(lib, library, seed)
        assertEquals(seed.id, radio.first().id)
        assertEquals(50, radio.size)
        assertFalse("The Highway Men" in artists(radio))
        assertFalse("Night Brass" in artists(radio))
        assertTrue(artists(radio).toSet().containsAll(listOf("Fjord Kids", "Paper Lanterns", "Cold Tram")))
        assertSpread(artists(radio))
        assertEquals(radio, Taste.radio(lib, library, seed))
    }

    @Test fun everyRadioAndEveryDaysMixIsSpread() {
        val lib = Taste.library(library, plays = library.filter { it.artist == "Cold Tram" }.associate { it.id to 2 })
        for (seed in library) {
            val radio = artists(Taste.radio(lib, library, seed))
            assertSpread(radio)
            val counts = radio.groupingBy { it }.eachCount()
            if (counts.size >= 4) assertTrue(counts.toString(), counts.values.all { it <= 13 })
        }
        val byId = library.associateBy { it.id }
        for (day in 20_000L until 20_030L) assertSpread(Taste.dailyMix(lib, day)!!.map { Taste.artistOf(byId.getValue(it)) })
    }

    @Test fun aRadioWithoutAlikeArtistsPlaysMoreOfTheArtistItself() {
        val lib = Taste.library(library)
        val seed = library.first { it.artist == "Night Brass" }
        val radio = Taste.radio(lib, library, seed)
        assertEquals(setOf("Night Brass"), artists(radio).toSet())
    }

    @Test fun aCompilationCountsByTheSongsOwnArtist() {
        val s = song("c1", "Fjord Kids", 99, albumArtist = "Various Artists")
        assertEquals("Fjord Kids", Taste.artistOf(s))
        assertEquals("Paper Lanterns", Taste.artistOf(song("c2", "Paper Lanterns feat. Someone", 98, albumArtist = "Paper Lanterns")))
        assertEquals("Solo", Taste.artistOf(song("c3", "Solo", 97, albumArtist = null)))
    }

    @Test fun everySongCarriesTheGenresOfItsAlbum() {
        // One track tagged differently on an album still gives the album both tags.
        val album = listOf(song("a1", "X", 500, "Indie Pop"), song("a2", "X", 500, "Indie Rock"), song("a3", "X", 500, null))
        val lib = Taste.library(album)
        lib.songs.forEach { assertEquals(setOf("indie pop", "indie rock"), it.genres) }
    }

    @Test fun theCopyOnTheServerAddsItsPlaysAndLike() {
        val local = song("local", "Fjord Kids", 1, "Indie Pop", title = "Same song")
        val server = song("server", "Fjord Kids", 2, "Indie Pop", title = "Same song", remote = true)
        val lib = Taste.library(listOf(local), plays = mapOf("local" to 2, "server" to 5), liked = setOf("server"), copies = listOf(local, server))
        assertEquals(7, lib.songs.single().plays)
        assertTrue(lib.songs.single().liked)
    }

    @Test fun playlistsWithTheServerCopyStillCount() {
        val jazz = library.filter { it.artist == "Night Brass" }
        val indie = library.filter { it.artist == "Cold Tram" }
        val serverJazz = jazz.first().copy(id = "srv-jazz", navidromeId = "srv-jazz", albumId = 777)
        val lists = listOf(listOf("srv-jazz", indie[0].id), listOf(jazz[3].id, indie[4].id))
        val lib = Taste.library(library, playlists = lists, copies = library + serverJazz)
        assertTrue(lib.alike("Night Brass", "Cold Tram") > lib.alike("Night Brass", "The Highway Men"))
    }

    @Test fun theDailyMixIsOneGroupOfAlikeArtistsAndNewEachDay() {
        val plays = library.filter { it.artist == "Fjord Kids" }.associate { it.id to 3 }
        val lib = Taste.library(library, plays = plays)
        val monday = Taste.dailyMix(lib, epochDay = 20_000)!!
        val tuesday = Taste.dailyMix(lib, epochDay = 20_001)!!
        val byId = library.associateBy { it.id }
        val mondayArtists = monday.map { Taste.artistOf(byId.getValue(it)) }
        assertEquals(50, monday.size)
        assertTrue("Fjord Kids" in mondayArtists)
        assertFalse("The Highway Men" in mondayArtists)
        assertFalse("Night Brass" in mondayArtists)
        assertSpread(mondayArtists)
        assertEquals(monday, Taste.dailyMix(lib, epochDay = 20_000))
        assertTrue(monday != tuesday)
    }

    @Test fun aLibraryWithoutAlikeArtistsHasNoDailyMixOfItsOwn() {
        val lib = Taste.library(songs("A", "Jazz", 1960) + songs("B", "Heartland Rock", 1980) + songs("C", "Techno", 2000))
        assertEquals(null, Taste.dailyMix(lib, epochDay = 20_000))
    }

    @Test fun fairKeepsEveryArtistToAQuarterAndSpreadsThem() {
        val heavy = (1..40).map { song("h$it", "Heavy", 1, "Rock") } + (1..40).map { song("o$it", "Other $it", 100L + it, "Rock") }
        val list = Taste.fair(heavy, size = 40)
        assertEquals(40, list.size)
        assertTrue(artists(list).count { it == "Heavy" } <= 10)
        assertSpread(artists(list))
    }

    @Test fun aQuarterOfTheListAsItComesOut() {
        // Your Mix asks for 60, but one artist has far more: the list gets shorter and the quarter with it.
        val songs = (1..40).map { song("f$it", "Fav", 1) } + (1..41).map { song("x$it", "Other ${it % 20}", 100L + it) }
        val list = Taste.fair(songs, size = 60)
        assertTrue(artists(list).count { it == "Fav" } <= list.size / 4)
        assertSpread(artists(list))
    }

    @Test fun shuffleKeepsArtistsApartAndTheOrderOtherwise() {
        val queue = (0 until 300).map { i -> song("s$i", "Artist ${i % 40}", i % 40L + 1) }.shuffled(kotlin.random.Random(3))
        val order = Taste.keepApart(queue)
        assertEquals(queue.toSet(), order.toSet())
        assertSpread(artists(order))
        // Already apart: nothing moves.
        val apart = (0 until 40).map { i -> song("p$i", "Artist $i", i.toLong()) }
        assertEquals(apart, Taste.keepApart(apart))
    }

    @Test fun shuffleWithOneBigArtistKeepsTheGapAsWideAsItCan() {
        // A quarter by one artist: exactly every fourth song.
        val queue = (0 until 10).map { song("big$it", "Big", 1) } + (0 until 30).map { song("o$it", "Other $it", 10L + it) }
        val order = Taste.keepApart(queue.shuffled(kotlin.random.Random(5)))
        assertSpread(artists(order))
        // Two artists only: they take turns.
        val two = (0 until 8).map { song("a$it", "A", 1) } + (0 until 8).map { song("b$it", "B", 2) }
        val turns = artists(Taste.keepApart(two))
        for (i in 1 until turns.size) assertTrue(turns.toString(), turns[i] != turns[i - 1])
    }

    @Test fun shuffleCountsTheSongThatPlays() {
        val playing = song("now", "A", 1)
        val rest = listOf(song("a2", "A", 1), song("b", "B", 2), song("c", "C", 3), song("d", "D", 4))
        val order = Taste.keepApart(rest, before = listOf(playing))
        assertTrue(artists(order).take(3).none { it == "A" })
    }

    @Test fun shuffleOfTenThousandSongsIsQuick() {
        val queue = (0 until 10_000).map { i -> song("q$i", "Artist ${i % 900}", i % 2000L) }.shuffled(kotlin.random.Random(1))
        val start = System.nanoTime()
        val order = Taste.keepApart(queue)
        val ms = (System.nanoTime() - start) / 1_000_000
        assertEquals(10_000, order.size)
        assertSpread(artists(order))
        assertTrue("took $ms ms", ms < 2_000)
    }
}
