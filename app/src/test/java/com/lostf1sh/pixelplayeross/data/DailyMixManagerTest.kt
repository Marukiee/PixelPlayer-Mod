package com.lostf1sh.pixelplayeross.data

import android.content.Context
import com.lostf1sh.pixelplayeross.data.database.EngagementDao
import com.lostf1sh.pixelplayeross.data.database.SongEngagementEntity
import com.lostf1sh.pixelplayeross.data.recommend.TasteInputs
import com.lostf1sh.pixelplayeross.data.model.Song
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import java.io.File
import java.util.Calendar
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class DailyMixManagerTest {

    @TempDir
    lateinit var tempDir: File

    @Test
    fun `daily mix rotates between days when nothing has been played`() = runTest {
        val context = mockk<Context> { every { filesDir } returns tempDir }
        val dao = mockk<EngagementDao> { coEvery { getAllEngagements() } returns emptyList() }
        val manager = DailyMixManager(context, dao, TasteInputs.NONE)
        // Distinct artists and genres so diversity caps do not decide the pick.
        val songs = (1..300).map { song(it) }

        val monday = manager.generateDailyMix(songs, calendar = day(2025, Calendar.MARCH, 3)).map { it.id }
        val mondayAgain = manager.generateDailyMix(songs, calendar = day(2025, Calendar.MARCH, 3)).map { it.id }
        val tuesday = manager.generateDailyMix(songs, calendar = day(2025, Calendar.MARCH, 4)).map { it.id }

        assertEquals(monday, mondayAgain)
        val overlap = monday.intersect(tuesday.toSet()).size
        assertTrue(overlap < monday.size / 2, "expected a mostly new mix, overlap=$overlap")
    }

    @Test
    fun `daily mix is one group of alike artists, spread`() = runTest {
        val context = mockk<Context> { every { filesDir } returns tempDir }
        val library = artist("Fjord Kids", "Indie Pop", 1) + artist("Paper Lanterns", "Indie Pop; Indie Folk", 3) +
            artist("Cold Tram", "Indie Rock; Indie Pop", 5) + artist("The Highway Men", "Heartland Rock", 7) +
            artist("Night Brass", "Jazz", 9)
        // The rock band is played most, but alone in its genre: the mix goes to the group around the indie bands.
        val plays = library.filter { it.artist == "The Highway Men" || it.artist == "Fjord Kids" }.map {
            SongEngagementEntity(songId = it.id, playCount = if (it.artist == "Fjord Kids") 3 else 5, totalPlayDurationMs = 0L, lastPlayedTimestamp = 0L)
        }
        val dao = mockk<EngagementDao> { coEvery { getAllEngagements() } returns plays }
        val manager = DailyMixManager(context, dao, TasteInputs.NONE)

        val mix = manager.generateDailyMix(library, calendar = day(2026, Calendar.DECEMBER, 2))
        val artists = mix.map { it.albumArtist }

        assertEquals(50, mix.size)
        assertEquals(setOf("Fjord Kids", "Paper Lanterns", "Cold Tram"), artists.toSet())
        for (i in artists.indices) for (j in i + 1..minOf(i + 2, artists.lastIndex)) {
            assertTrue(artists[i] != artists[j], "same artist at $i and $j: $artists")
        }
        assertEquals(mix, manager.generateDailyMix(library, calendar = day(2026, Calendar.DECEMBER, 2)))
    }

    private fun artist(name: String, genre: String, firstAlbum: Long) = (0..1).flatMap { a ->
        (1..12).map { n ->
            song(0).copy(
                id = "$name-$a-$n", title = "$name $a $n", artist = name, albumArtist = name, artistId = name.hashCode().toLong(),
                album = "$name $a", albumId = firstAlbum + a, genre = genre, year = 2010 + a
            )
        }
    }

    private fun day(year: Int, month: Int, dayOfMonth: Int) =
        Calendar.getInstance().apply { set(year, month, dayOfMonth) }

    private fun song(index: Int) = Song(
        id = index.toString(),
        title = "Song $index",
        artist = "Artist $index",
        artistId = index.toLong(),
        album = "Album",
        albumId = 1L,
        path = "/music/$index.mp3",
        contentUriString = "content://media/external/audio/media/$index",
        albumArtUriString = null,
        duration = 180_000L,
        genre = "Genre $index",
        // Newest songs used to win every day through the novelty score alone.
        dateAdded = System.currentTimeMillis() - index * 86_400_000L,
        mimeType = "audio/mpeg",
        bitrate = 320_000,
        sampleRate = 44_100
    )
}
