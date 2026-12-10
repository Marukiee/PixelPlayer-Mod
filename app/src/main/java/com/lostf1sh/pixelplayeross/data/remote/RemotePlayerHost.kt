package com.lostf1sh.pixelplayeross.data.remote

import android.content.ComponentName
import android.content.Context
import android.media.AudioManager
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.core.content.ContextCompat
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.lostf1sh.pixelplayeross.data.database.MusicDao
import com.lostf1sh.pixelplayeross.data.database.SongEntity
import com.lostf1sh.pixelplayeross.data.database.SourceType
import com.lostf1sh.pixelplayeross.data.database.toSong
import com.lostf1sh.pixelplayeross.data.jam.jamBy
import com.lostf1sh.pixelplayeross.data.navidrome.NavidromeRepository
import com.lostf1sh.pixelplayeross.data.preferences.UserPreferencesRepository
import com.lostf1sh.pixelplayeross.data.service.MusicService
import com.lostf1sh.pixelplayeross.utils.MediaItemBuilder
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONObject
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * The playing side: carries out what the controlling phone asks, on this phone's own player and files, and reports
 * back where it is. When the line drops the music simply plays on, like on an mp3 player.
 */
@Singleton
@OptIn(UnstableApi::class)
class RemotePlayerHost @Inject constructor(
    @ApplicationContext private val context: Context,
    private val musicDao: MusicDao,
    private val navidrome: NavidromeRepository,
    private val preferences: UserPreferencesRepository
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val audio = context.getSystemService(AudioManager::class.java)

    private val _controllerName = MutableStateFlow<String?>(null)

    /** The phone that controls this one right now, or null. */
    val controllerName: StateFlow<String?> = _controllerName.asStateFlow()

    /**
     * Mod: every open line. Lines that only look (the Mac's Connect, another phone's search) live side by side and all
     * get the state; one of them at most is [session], the controller whose queue this phone plays.
     */
    private val links = mutableListOf<RemoteLink>()
    private var session: RemoteLink? = null
    private var tickJob: Job? = null
    private var stateJob: Job? = null
    private var volumeCheckJob: Job? = null
    private var lastRequestedVolume = -1
    private var player: MediaController? = null

    /** The controller's queue as far as it is on this phone. */
    private var queueId = 0L
    private var placed: List<Placed> = emptyList()

    /** One song this host put in the player: the player's media id, the controller's id, and where it was in the queue it sent. */
    private data class Placed(val mediaId: String, val remoteId: String, val sentIndex: Int)

    /** Mod: bumped whenever this phone's own queue changes, so a controller knows its copy is old. */
    private var ownRev = 0L
    private var ownQueueJob: Job? = null
    /** Songs of the own queue as they travel, by media id; filled from the database when the queue is sent. */
    private val trackCache = object : LinkedHashMap<String, RemoteTrack>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, RemoteTrack>?) = size > TRACK_CACHE_SIZE
    }

    private var matcher: RemoteTrackMatcher? = null
    private var entities: Map<String, SongEntity> = emptyMap()
    private var matcherBuiltAt = 0L

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            if (events.containsAny(
                    Player.EVENT_MEDIA_ITEM_TRANSITION,
                    Player.EVENT_PLAY_WHEN_READY_CHANGED,
                    Player.EVENT_IS_PLAYING_CHANGED,
                    Player.EVENT_POSITION_DISCONTINUITY,
                    Player.EVENT_PLAYBACK_STATE_CHANGED,
                    Player.EVENT_TIMELINE_CHANGED
                )
            ) {
                scheduleState()
            }
            // Mod: the own queue changed (or moved on): the controller gets the new window.
            if (events.contains(Player.EVENT_TIMELINE_CHANGED)) ownRev++
            if (events.containsAny(Player.EVENT_TIMELINE_CHANGED, Player.EVENT_MEDIA_ITEM_TRANSITION)) scheduleOwnQueue()
        }
    }

    /**
     * A controller dialled in. It only looks until its hello asks for a session or it sends a queue; lines that look stay
     * side by side (Mod, 2026-12-10: the Mac's Connect and another phone's search may both look at this phone). May be
     * called from any thread.
     */
    fun attach(newLink: RemoteLink) {
        scope.launch {
            links += newLink
            // Too many lines that only look: the oldest of them goes (a session line always stays).
            while (links.size > MAX_LINKS) {
                val oldest = links.firstOrNull { it !== session && it !== newLink } ?: break
                links.remove(oldest)
                oldest.send(RemoteProtocol.bye())
                oldest.close()
            }
            launch {
                newLink.messages.collect { message ->
                    runCatching { handle(newLink, message) }.onFailure { Timber.tag(TAG).w(it, "Could not carry out %s", message.optString("t")) }
                }
                dropLink(newLink)
            }
            if (tickJob?.isActive != true) {
                tickJob = launch {
                    while (isActive && links.isNotEmpty()) {
                        delay(TICK_MS)
                        val now = SystemClock.uptimeMillis()
                        links.filter { now - it.lastReceivedAt > SILENT_LIMIT_MS }.forEach {
                            Timber.tag(TAG).i("Controller went quiet, closing the line")
                            dropLink(it)
                            it.close()
                        }
                        sendState()
                    }
                }
            }
        }
    }

    private fun dropLink(gone: RemoteLink) {
        links.remove(gone)
        if (session === gone) {
            session = null
            _controllerName.value = null
        }
    }

    /** [from] takes over: it becomes the session, and an earlier session line is let go. Lines that only look stay. */
    private fun takeOver(from: RemoteLink, name: String?) {
        val old = session
        session = from
        _controllerName.value = name?.takeIf { it.isNotBlank() } ?: from.peerName
        if (old != null && old !== from) {
            links.remove(old)
            old.send(RemoteProtocol.bye())
            old.close()
        }
    }

    /** The remote player was turned off: lets every controller know and stops listening to them. */
    fun detachAll() {
        scope.launch {
            val all = links.toList()
            links.clear()
            session = null
            _controllerName.value = null
            all.forEach { it.send(RemoteProtocol.bye()) }
            delay(150)
            all.forEach { it.close() }
        }
    }

    private suspend fun handle(from: RemoteLink, message: JSONObject) {
        if (from !in links) return
        when (message.optString("t")) {
            RemoteProtocol.HELLO -> {
                if (message.optBoolean("session")) takeOver(from, message.optString("name"))
                val hello = RemoteProtocol.hello(RemoteTransport.ownName(context), ROLE, listOf(RemoteProtocol.CAP_OWN))
                // Mod: the Navidrome address only goes to a paired Bluetooth controller, never over the network.
                if (from.secureBluetooth) serverInfo()?.let { hello.put(RemoteProtocol.SERVER, it) }
                from.send(hello)
                ensurePlayer()
                sendOwnQueue(from)
                sendState()
            }
            RemoteProtocol.PING -> sendState(from)
            RemoteProtocol.OWN_GET -> sendOwnQueue(from)
            RemoteProtocol.OWN -> ownCommand(message)
            RemoteProtocol.QUEUE -> {
                if (session !== from) takeOver(from, null)
                applyQueue(message)
            }
            // A jump names a song of the session's queue: only that controller can.
            RemoteProtocol.JUMP -> if (from === session) jump(message)
            RemoteProtocol.PLAY -> ensurePlayer()?.let { p ->
                if (p.playbackState == Player.STATE_IDLE) p.prepare()
                if (p.playbackState == Player.STATE_ENDED) p.seekTo(p.currentMediaItemIndex, 0)
                p.play()
            }
            RemoteProtocol.PAUSE -> ensurePlayer()?.pause()
            RemoteProtocol.SEEK -> ensurePlayer()?.seekTo(message.optLong("pos").coerceAtLeast(0))
            RemoteProtocol.VOLUME -> setVolume(from, message.optInt("v", -1))
            RemoteProtocol.BYE -> {
                dropLink(from)
                from.close()
            }
        }
        if (message.optString("t") in COMMANDS) sendState()
    }

    private suspend fun applyQueue(message: JSONObject) {
        val qid = message.optLong("qid")
        val array = message.optJSONArray("items") ?: return
        val items = List(array.length()) { RemoteTrack.fromJson(array.getJSONObject(it)) }
        val index = message.optInt("index").coerceIn(0, (items.size - 1).coerceAtLeast(0))
        val positionMs = message.optLong("pos").coerceAtLeast(0)
        val play = message.optBoolean("play")
        val repeat = message.optInt("repeat", Player.REPEAT_MODE_OFF)
        val songs = resolve(items)
        val p = ensurePlayer() ?: return
        val missing = items.indices.filter { songs[it] == null }.map { items[it].id }
        val foundIndices = items.indices.filter { songs[it] != null }
        if (foundIndices.isEmpty()) {
            queueId = qid
            placed = emptyList()
            p.pause()
            session?.send(RemoteProtocol.queued(qid, missing, 0))
            return
        }
        // The wanted song, or the first one after it that is here; the song before it when none follows.
        val start = foundIndices.firstOrNull { it >= index } ?: foundIndices.last()
        // Nothing left to play after the wanted song: wait on the last one there is instead of playing back.
        val playNow = play && start >= index
        val startInFound = foundIndices.indexOf(start)
        val newPlaced = foundIndices.map { Placed(songs[it]!!.id.toString(), items[it].id, it) }
        val mediaItems = foundIndices.map { MediaItemBuilder.build(songs[it]!!.toSong()) }

        // The controller decides the order.
        if (p.shuffleModeEnabled) p.shuffleModeEnabled = false
        if (p.repeatMode != repeat) p.repeatMode = repeat

        val playingNow = currentPlacedIndex(p)?.let { placed[it] }
        val keepsCurrent = playingNow != null && start == index && playingNow.mediaId == newPlaced[startInFound].mediaId &&
            p.playbackState != Player.STATE_IDLE && p.playbackState != Player.STATE_ENDED
        if (keepsCurrent) {
            // Only the songs around the current one changed: swap those, the song plays on without a hitch.
            val current = p.currentMediaItemIndex
            if (current + 1 < p.mediaItemCount) p.removeMediaItems(current + 1, p.mediaItemCount)
            if (current > 0) p.removeMediaItems(0, current)
            val after = mediaItems.subList(startInFound + 1, mediaItems.size)
            val before = mediaItems.subList(0, startInFound)
            if (after.isNotEmpty()) p.addMediaItems(after)
            if (before.isNotEmpty()) p.addMediaItems(0, before)
            if (abs(p.currentPosition - positionMs) > KEEP_POSITION_TOLERANCE_MS) p.seekTo(positionMs)
        } else {
            p.setMediaItems(mediaItems, startInFound, if (start == index) positionMs else 0L)
            p.prepare()
        }
        p.playWhenReady = playNow
        queueId = qid
        placed = newPlaced
        session?.send(RemoteProtocol.queued(qid, missing, foundIndices.size))
        sendState()
    }

    private suspend fun jump(message: JSONObject) {
        val p = ensurePlayer() ?: return
        if (message.optLong("qid") != queueId) return
        val id = message.optString("id")
        val sentIndex = message.optInt("index")
        val target = placed.indices.filter { placed[it].remoteId == id }.minByOrNull { abs(placed[it].sentIndex - sentIndex) } ?: return
        // The queue may have been edited on this phone since: find the song where it is now.
        val playerIndex = if (target < p.mediaItemCount && p.getMediaItemAt(target).mediaId == placed[target].mediaId) {
            target
        } else {
            (0 until p.mediaItemCount).filter { p.getMediaItemAt(it).mediaId == placed[target].mediaId }
                .minByOrNull { abs(it - target) } ?: return
        }
        p.seekTo(playerIndex, message.optLong("pos").coerceAtLeast(0))
        if (p.playbackState == Player.STATE_IDLE) p.prepare()
        p.playWhenReady = message.optBoolean("play", p.playWhenReady)
    }

    /** This phone's copy of each song, or null where it has none. Builds the index once and again when a song is missing. */
    private suspend fun resolve(items: List<RemoteTrack>): List<SongEntity?> = withContext(Dispatchers.IO) {
        fun lookup(m: RemoteTrackMatcher) = items.map { track -> m.match(track)?.let { entities[it.id] } }
        var m = matcher
        if (m == null || SystemClock.elapsedRealtime() - matcherBuiltAt > MATCHER_MAX_AGE_MS) m = buildMatcher()
        var result = lookup(m)
        if (result.any { it == null } && SystemClock.elapsedRealtime() - matcherBuiltAt > MATCHER_REFRESH_MS) {
            m = buildMatcher()
            result = lookup(m)
        }
        result
    }

    private suspend fun buildMatcher(): RemoteTrackMatcher {
        val local = musicDao.getAllSongsList().filter { it.sourceType == SourceType.LOCAL }
        entities = local.associateBy { it.id.toString() }
        val m = RemoteTrackMatcher(local.map {
            LocalCandidate(it.id.toString(), it.filePath, it.title, it.artistName, it.albumName, it.duration)
        })
        matcher = m
        matcherBuiltAt = SystemClock.elapsedRealtime()
        Timber.tag(TAG).d("Indexed %d local songs", m.size)
        return m
    }

    private fun currentPlacedIndex(p: Player): Int? {
        val mediaId = p.currentMediaItem?.mediaId ?: return null
        val index = p.currentMediaItemIndex
        if (placed.getOrNull(index)?.mediaId == mediaId) return index
        return placed.indices.filter { placed[it].mediaId == mediaId }.minByOrNull { abs(it - index) }
    }

    private fun setVolume(from: RemoteLink, percent: Int) {
        if (percent < 0) return
        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        val index = (percent.coerceIn(0, 100) * max / 100f).roundToInt()
        runCatching { audio.setStreamVolume(AudioManager.STREAM_MUSIC, index, 0) }
            .onFailure { Timber.tag(TAG).w(it, "Could not set the volume") }
        // With headphones or a cable, Android holds the volume at a safe level until someone confirms its warning on
        // this phone. Then the controller should say so instead of the slider just springing back. Only the last
        // value of a drag counts, or going up and back down would look like being held.
        lastRequestedVolume = index
        volumeCheckJob?.cancel()
        volumeCheckJob = scope.launch {
            delay(VOLUME_CHECK_MS)
            if (index == lastRequestedVolume && audio.getStreamVolume(AudioManager.STREAM_MUSIC) < index) {
                if (from in links) from.send(RemoteProtocol.volumeHeld())
            }
        }
    }

    private fun volumePercent(): Int {
        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        return (audio.getStreamVolume(AudioManager.STREAM_MUSIC) * 100f / max).roundToInt()
    }

    private fun scheduleState() {
        if (links.isEmpty()) return
        stateJob?.cancel()
        stateJob = scope.launch {
            delay(STATE_DEBOUNCE_MS)
            sendState()
        }
    }

    // ─── Mod: this phone's own music, for a controller that only looks ─────

    /**
     * True while the phone plays its own music: not the session's queue. With no session line, whatever plays is the
     * phone's own (a controller that left behind its queue no longer steers it).
     */
    private fun playsOwn(p: Player): Boolean = p.currentMediaItem != null && (session == null || currentPlacedIndex(p) == null)

    private fun scheduleOwnQueue() {
        if (links.isEmpty()) return
        ownQueueJob?.cancel()
        ownQueueJob = scope.launch {
            delay(OWN_QUEUE_DEBOUNCE_MS)
            sendOwnQueue()
        }
    }

    /** Mod: the Navidrome address for the hello, while logged in to Navidrome; nothing for Jellyfin or no server. */
    private suspend fun serverInfo(): JSONObject? = runCatching {
        if (!navidrome.isLoggedIn) return@runCatching null
        RemoteProtocol.serverInfo(
            navidrome.serverUrl,
            navidrome.username,
            preferences.sonosHomeAddressFlow.first(),
            preferences.sonosCoverAddressFlow.first()
        )
    }.getOrNull()

    /**
     * Sends the window of the own queue around the song that plays, to [to] or to every line; nothing while the session's
     * queue plays.
     */
    private suspend fun sendOwnQueue(to: RemoteLink? = null) {
        if (links.isEmpty()) return
        val p = player ?: return
        if (!playsOwn(p)) return
        val total = p.mediaItemCount
        val index = p.currentMediaItemIndex.coerceIn(0, (total - 1).coerceAtLeast(0))
        val offset = (index - OWN_BEFORE).coerceAtLeast(0)
        val end = (index + OWN_AFTER).coerceAtMost(total)
        val rev = ownRev
        val by = (offset until end).map { p.getMediaItemAt(it).jamBy() }
        val items = tracksFor(p, offset until end)
        // The queue changed while the songs were looked up: the newer one is on its way.
        if (rev != ownRev) return
        val message = RemoteProtocol.ownQueue(rev, index, offset, total, items, by)
        if (to != null) { if (to in links) to.send(message) } else links.forEach { it.send(message) }
    }

    /** The songs at [range] as they travel, with their file path from the database where the phone has the file. */
    private suspend fun tracksFor(p: Player, range: IntRange): List<RemoteTrack> {
        val items = range.map { p.getMediaItemAt(it) }
        val unknown = items.map { it.mediaId }.filter { it !in trackCache }.mapNotNull { it.toLongOrNull() }.distinct()
        if (unknown.isNotEmpty()) {
            val found = withContext(Dispatchers.IO) {
                runCatching { unknown.chunked(500).flatMap { musicDao.getSongsByIdsListSimple(it) } }.getOrDefault(emptyList())
            }
            found.forEach { e ->
                trackCache[e.id.toString()] = RemoteTrack(e.id.toString(), RemoteTrack.pathTail(e.filePath), e.title, e.artistName, e.albumName, e.duration)
            }
        }
        return items.map { item -> trackCache[item.mediaId] ?: trackFromMetadata(item) }
    }

    private fun trackFromMetadata(item: androidx.media3.common.MediaItem): RemoteTrack {
        val m = item.mediaMetadata
        return RemoteTrack(
            item.mediaId, "", m.title?.toString().orEmpty(), m.artist?.toString().orEmpty(),
            m.albumTitle?.toString().orEmpty(), m.durationMs ?: 0L
        )
    }

    /**
     * A change to the own queue from the controller. The song is named by its id and where the controller saw it, and
     * found where it is now (the nearest copy), so a queue that moved in the meantime changes the right song. Only the
     * songs after the one that plays move or go; nothing happens while the controller's own queue plays.
     */
    private fun ownCommand(message: JSONObject) {
        val p = player ?: return
        if (!playsOwn(p)) return
        val current = p.currentMediaItemIndex
        fun target(): Int? {
            val id = message.optString("id").takeIf { it.isNotEmpty() } ?: return null
            val hint = message.optInt("index", current)
            return (0 until p.mediaItemCount).filter { p.getMediaItemAt(it).mediaId == id }.minByOrNull { abs(it - hint) }
        }
        when (message.optString("do")) {
            OwnCommand.JUMP -> target()?.let {
                p.seekTo(it, 0)
                if (p.playbackState == Player.STATE_IDLE) p.prepare()
                p.play()
            }
            OwnCommand.NEXT -> if (p.hasNextMediaItem()) p.seekToNextMediaItem()
            OwnCommand.PREVIOUS ->
                if (p.currentPosition > RESTART_AFTER_MS || !p.hasPreviousMediaItem()) p.seekTo(0) else p.seekToPreviousMediaItem()
            OwnCommand.MOVE -> {
                val from = target() ?: return
                val to = message.optInt("to", -1)
                if (from > current && to > current && to < p.mediaItemCount && from != to) p.moveMediaItem(from, to)
            }
            OwnCommand.REMOVE -> target()?.takeIf { it > current }?.let { p.removeMediaItem(it) }
            OwnCommand.PLAY_NEXT -> target()?.takeIf { it > current + 1 }?.let { p.moveMediaItem(it, current + 1) }
            OwnCommand.CLEAR -> if (current + 1 < p.mediaItemCount) p.removeMediaItems(current + 1, p.mediaItemCount)
        }
    }

    /** The state, to [to] or to every line. */
    private fun sendState(to: RemoteLink? = null) {
        if (links.isEmpty()) return
        val p = player
        val remoteId = p?.let { currentPlacedIndex(it) }?.let { placed[it].remoteId }
        val state = RemotePlayerState(
            queueId = queueId,
            currentId = remoteId,
            foreign = p?.currentMediaItem != null && placed.isNotEmpty() && remoteId == null,
            positionMs = p?.currentPosition ?: 0L,
            durationMs = p?.duration?.takeIf { it > 0 } ?: 0L,
            playWhenReady = p?.playWhenReady == true,
            isPlaying = p?.isPlaying == true,
            volumePercent = volumePercent(),
            volumeSteps = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        )
        // Mod: what the phone plays by itself, so a controller that only looks can show it.
        val own = p?.takeIf { playsOwn(it) }?.currentMediaItem?.let { item ->
            RemoteProtocol.ownNow(ownRev, p.currentMediaItemIndex, trackCache[item.mediaId] ?: trackFromMetadata(item))
        }
        val message = RemoteProtocol.state(state, own)
        if (to != null) { if (to in links) to.send(message) } else links.forEach { it.send(message) }
    }

    /** A controller to this app's own media session, so the music plays with the usual notification and queue. */
    private suspend fun ensurePlayer(): MediaController? {
        player?.let { if (it.isConnected) return it }
        player = null
        val token = SessionToken(context, ComponentName(context, MusicService::class.java))
        val future = MediaController.Builder(context, token).buildAsync()
        val controller = suspendCancellableCoroutine<MediaController?> { cont ->
            future.addListener({
                cont.resume(runCatching { future.get() }.onFailure { Timber.tag(TAG).w(it, "No media session") }.getOrNull())
            }, ContextCompat.getMainExecutor(context))
            cont.invokeOnCancellation { MediaController.releaseFuture(future) }
        } ?: return null
        controller.addListener(listener)
        player = controller
        return controller
    }

    private companion object {
        const val TAG = "RemotePlayerHost"
        const val ROLE = "player"
        const val TICK_MS = 1_000L
        const val STATE_DEBOUNCE_MS = 80L
        /** The controller pings every two seconds; this much silence means it is gone. */
        const val SILENT_LIMIT_MS = 12_000L
        const val KEEP_POSITION_TOLERANCE_MS = 3_000L
        const val VOLUME_CHECK_MS = 250L
        const val MATCHER_MAX_AGE_MS = 10 * 60_000L
        const val MATCHER_REFRESH_MS = 30_000L
        val COMMANDS = setOf(
            RemoteProtocol.JUMP, RemoteProtocol.PLAY, RemoteProtocol.PAUSE, RemoteProtocol.SEEK, RemoteProtocol.VOLUME, RemoteProtocol.OWN
        )
        const val TRACK_CACHE_SIZE = 600
        /** Lines open at once; a busy Connect search on two devices stays well under this. */
        const val MAX_LINKS = 6
        /** The window of the own queue that travels: a few songs before the one that plays and plenty after it. */
        const val OWN_BEFORE = 20
        const val OWN_AFTER = 200
        const val OWN_QUEUE_DEBOUNCE_MS = 150L
        const val RESTART_AFTER_MS = 3_000L
    }
}
