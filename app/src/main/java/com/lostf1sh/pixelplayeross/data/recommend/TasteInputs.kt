package com.lostf1sh.pixelplayeross.data.recommend

import android.content.Context
import com.lostf1sh.pixelplayeross.data.database.EngagementDao
import com.lostf1sh.pixelplayeross.data.navidrome.NavidromeRepository
import com.lostf1sh.pixelplayeross.data.network.navidrome.NavidromeApiService
import com.lostf1sh.pixelplayeross.data.preferences.PlaylistPreferencesRepository
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import timber.log.Timber
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Mod: what the list rules ([Taste], [Recommend]) need besides the songs: how often each song was played, your
 * playlists, and the server's similar artists.
 */
interface TasteInputs {
    /** Plays per song id. */
    suspend fun plays(): Map<String, Int>

    /** Song ids per playlist of yours: on the phone and from Navidrome, not the mixes or saved queues. */
    suspend fun playlists(): List<List<String>>

    /** The server's alike artists per artist, as far as asked before (kept a month). */
    fun similar(): Map<String, List<String>>

    /** Asks the server for the similar artists of [artists] it doesn't know from this month, waiting [waitMs] at most. */
    suspend fun askServer(artists: List<String>, waitMs: Long)

    companion object {
        /** Nothing known: for tests. */
        val NONE = object : TasteInputs {
            override suspend fun plays() = emptyMap<String, Int>()
            override suspend fun playlists() = emptyList<List<String>>()
            override fun similar() = emptyMap<String, List<String>>()
            override suspend fun askServer(artists: List<String>, waitMs: Long) = Unit
        }
    }
}

@Singleton
class AppTasteInputs @Inject constructor(
    private val engagementDao: EngagementDao,
    private val playlistRepository: PlaylistPreferencesRepository,
    private val similarArtists: SimilarArtists,
) : TasteInputs {
    override suspend fun plays(): Map<String, Int> =
        engagementDao.getAllEngagements().associate { it.songId to it.playCount }

    override suspend fun playlists(): List<List<String>> =
        playlistRepository.userPlaylistsFlow.first().filterNot { it.isQueueGenerated }.map { it.songIds }

    override fun similar(): Map<String, List<String>> = similarArtists.known()

    override suspend fun askServer(artists: List<String>, waitMs: Long) {
        // The asking runs on in the background when the wait is over, so a server that doesn't answer (away from home)
        // holds a radio or a mix up [waitMs] at most, and the answer is there next time.
        val asking = artists.mapNotNull { similarArtists.ask(it) }
        if (asking.isNotEmpty()) withTimeoutOrNull(waitMs) { asking.awaitAll() }
    }
}

/**
 * Mod: the server's similar artists (Navidrome getArtistInfo2, which asks Last.fm), kept on the phone for a month so a
 * radio or a mix doesn't ask again each time; as SpotCopy's Similar.kt. Reads only: nothing is written to the server.
 */
@Singleton
class SimilarArtists @Inject constructor(
    @ApplicationContext context: Context,
    private val api: NavidromeApiService,
    private val navidromeRepository: NavidromeRepository,
) {
    private class Entry(val artists: List<String>, val atMillis: Long)

    private val file = File(context.filesDir, "similar_artists.json")
    private val mutex = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val asking = HashMap<String, Deferred<Unit>>()

    @Volatile
    private var entries: Map<String, Entry>? = null

    /** When the server last failed: not asked again for a while, so a radio away from home doesn't wait each time. */
    @Volatile
    private var failedAtMillis = 0L

    fun known(): Map<String, List<String>> = loaded().mapValues { it.value.artists }

    /**
     * Asks the server for [artist]'s similar artists unless they are known from this month; null when there is nothing
     * to ask. The asking goes on by itself, also when the one who asked stops waiting.
     */
    fun ask(artist: String): Deferred<Unit>? {
        val name = artist.trim()
        if (name.isEmpty() || !navidromeRepository.isLoggedIn || !api.hasCredentials()) return null
        val now = System.currentTimeMillis()
        if (now - failedAtMillis < RETRY_AFTER_FAILURE_MS) return null
        loaded()[name]?.let { if (now - it.atMillis < MONTH_MS) return null }
        synchronized(asking) {
            asking[name]?.let { return it }
            val job = scope.async(start = CoroutineStart.LAZY) {
                try {
                    fetchAndKeep(name)
                } finally {
                    synchronized(asking) { asking.remove(name) }
                }
            }
            asking[name] = job
            job.start()
            return job
        }
    }

    private suspend fun fetchAndKeep(name: String) {
        val found = try {
            fetch(name)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.tag(TAG).w(e, "Similar artists could not be read")
            null
        }
        if (found == null) {
            failedAtMillis = System.currentTimeMillis()
            return
        }
        mutex.withLock {
            entries = loaded() + (name to Entry(found, System.currentTimeMillis()))
            save()
        }
    }

    /** The server's similar artists of [name], or null when the server could not be read. */
    private suspend fun fetch(name: String): List<String>? {
        val artists = api.searchArtists(name, count = 5).getOrElse { return null }
        val id = artists.firstOrNull { it.optString("name").trim().equals(name, ignoreCase = true) }?.optString("id")
            ?.takeIf { it.isNotBlank() } ?: return emptyList()
        return api.getArtistInfo2(id, count = 30).getOrElse { return null }
    }

    private fun loaded(): Map<String, Entry> {
        entries?.let { return it }
        val read = runCatching {
            if (!file.exists()) return@runCatching emptyMap()
            val o = JSONObject(file.readText())
            o.keys().asSequence().associateWith { k ->
                val e = o.getJSONObject(k)
                val list = e.getJSONArray("a")
                Entry(List(list.length()) { list.getString(it) }, e.optLong("t"))
            }
        }.getOrElse { emptyMap() }
        entries = read
        return read
    }

    private fun save() {
        val o = JSONObject()
        entries.orEmpty().forEach { (k, v) -> o.put(k, JSONObject().put("a", JSONArray(v.artists)).put("t", v.atMillis)) }
        runCatching { file.writeText(o.toString()) }.onFailure { Timber.tag(TAG).w(it, "Similar artists not saved") }
    }

    private companion object {
        const val TAG = "SimilarArtists"
        const val MONTH_MS = 30L * 24 * 3600 * 1000
        const val RETRY_AFTER_FAILURE_MS = 10L * 60 * 1000
    }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class TasteModule {
    @Binds
    @Singleton
    abstract fun bindTasteInputs(impl: AppTasteInputs): TasteInputs
}
