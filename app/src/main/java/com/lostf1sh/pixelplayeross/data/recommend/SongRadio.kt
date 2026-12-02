package com.lostf1sh.pixelplayeross.data.recommend

import com.lostf1sh.pixelplayeross.data.model.Song
import com.lostf1sh.pixelplayeross.data.model.preferLocalCopies
import com.lostf1sh.pixelplayeross.data.repository.MusicRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Mod: song radio from your own library, as SpotCopy makes it (Mark, 2026-12-02: no Bruce Springsteen in a
 * Kakkmaddafakka radio). The song first, then 49 songs of its artist and of the artists most alike (genres, time, your
 * playlists, the server's similar artists), never artists that aren't alike, spread so the same artist never comes
 * within three songs.
 */
@Singleton
class SongRadio @Inject constructor(
    private val musicRepository: MusicRepository,
    private val inputs: TasteInputs,
) {
    suspend fun songsFor(seed: Song, liked: Set<String>): List<Song> = withContext(Dispatchers.IO) {
        val all = musicRepository.getAllSongsOnce()
        val songs = all.preferLocalCopies(all)
        // The server's similar artists of this artist, if they come quickly; kept a month after.
        inputs.askServer(listOf(Taste.artistOf(seed)), SERVER_WAIT_MS)
        val lib = Taste.library(songs, inputs.plays(), liked, inputs.playlists(), inputs.similar(), all)
        Taste.radio(lib, songs, seed, SIZE)
    }

    private companion object {
        const val SIZE = 50
        const val SERVER_WAIT_MS = 3_000L
    }
}
