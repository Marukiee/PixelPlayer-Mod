package com.lostf1sh.pixelplayeross.data.jam

import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.os.Bundle
import android.os.SystemClock
import android.util.Base64
import androidx.annotation.OptIn
import androidx.core.content.ContextCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import com.lostf1sh.pixelplayeross.data.database.MusicDao
import com.lostf1sh.pixelplayeross.data.database.SongEntity
import com.lostf1sh.pixelplayeross.data.database.toSong
import com.lostf1sh.pixelplayeross.data.remote.LocalCandidate
import com.lostf1sh.pixelplayeross.data.remote.RemoteTrack
import com.lostf1sh.pixelplayeross.data.remote.RemoteTrackMatcher
import com.lostf1sh.pixelplayeross.data.service.MusicService
import com.lostf1sh.pixelplayeross.utils.KEY_USER_QUEUE_ITEM
import com.lostf1sh.pixelplayeross.utils.MediaItemBuilder
import com.lostf1sh.pixelplayeross.utils.isUserQueueItem
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONObject
import timber.log.Timber
import java.io.ByteArrayOutputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume

/** Mod: in a queue item's extras, who added it to the Jam ([JamBy.encode]); the host's own songs have none. */
const val KEY_JAM_BY = "pixelplay.jam_by"

/** Who added this queue item to the Jam, or null. */
fun MediaItem.jamBy(): JamBy? = JamBy.decode(mediaMetadata.extras?.getString(KEY_JAM_BY))

/**
 * Mod: the Jam this phone hosts (SPOTCOPY-JAM-VOORSTEL.md). Its queue is the phone's own queue, wherever it plays, and
 * friends on the same Wi-Fi add to it. Its own listener and port, not the remote player's line: it only knows `jam_*`,
 * says nothing before it lets someone in, and each guest has limits (search 4/s, add 20/min, covers 4/s, lines 64 KB).
 * The same listener takes invites to someone else's Jam while this phone hosts none ([invites]).
 */
@Singleton
@OptIn(UnstableApi::class)
class JamHost @Inject constructor(
    @ApplicationContext private val context: Context,
    private val musicDao: MusicDao,
    private val nearby: JamNearby,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** Someone in the Jam or asking to come in, with their line and limits. */
    private class Guest(val person: JamPerson, val line: JamLine) {
        val search = JamBucket(4, 1_000, SystemClock::uptimeMillis)
        val add = JamBucket(20, 60_000, SystemClock::uptimeMillis)
        val cover = JamBucket(4, 1_000, SystemClock::uptimeMillis)
    }

    data class State(
        val on: Boolean = false,
        val jam: String = "",
        val control: Boolean = false,
        val guests: List<JamPerson> = emptyList(),
        /** People asking to come in, oldest first: a card asks about the first. */
        val asking: List<JamPerson> = emptyList(),
        /** The listener's port once it listens; 0 when it does not. */
        val port: Int = 0,
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    /** An invite to another Jam came in on the listener: who sent it and how to answer. */
    data class InviteIn(val from: JamDevice, val jam: String, val token: String)

    private val _invites = MutableSharedFlow<InviteIn>(extraBufferCapacity = 4)
    val invites: SharedFlow<InviteIn> = _invites.asSharedFlow()

    /** The name this phone shows, and its device name. */
    var who: String = ""
    var device: String = ""

    private var server: ServerSocket? = null
    private var acceptJob: Job? = null
    private var loop: Job? = null
    private var tickJob: Job? = null
    private val guests = mutableListOf<Guest>()
    private val asking = mutableListOf<Guest>()
    private var nextGid = 2
    private val tokens = HashMap<String, Long>()
    private var rev = 0L
    private var sentSignature: String? = null
    private var sent: JamWire.Window? = null

    private var player: MediaController? = null
    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            if (events.containsAny(
                    Player.EVENT_MEDIA_ITEM_TRANSITION, Player.EVENT_TIMELINE_CHANGED, Player.EVENT_IS_PLAYING_CHANGED,
                    Player.EVENT_PLAY_WHEN_READY_CHANGED, Player.EVENT_POSITION_DISCONTINUITY
                )
            ) scheduleTick()
        }
    }

    // The listener

    /** Listens for guests and invites: while the app is in front, or while this phone hosts. */
    fun listen(want: Boolean, wanted: Int = JamWire.DEFAULT_PORT) {
        if (want && server == null && acceptJob?.isActive != true) {
            acceptJob = scope.launch {
                val s = withContext(Dispatchers.IO) {
                    runCatching { ServerSocket().apply { reuseAddress = true; bind(InetSocketAddress(wanted)) } }.getOrNull()
                        ?: runCatching { ServerSocket(0) }.getOrNull()
                } ?: return@launch
                server = s
                _state.update { it.copy(port = s.localPort) }
                offer()
                launch(Dispatchers.IO) {
                    while (isActive && !s.isClosed) {
                        val socket = runCatching { s.accept() }.getOrNull() ?: break
                        socket.tcpNoDelay = true
                        val line = JamLine(socket)
                        launch(Dispatchers.Main.immediate) { serve(line) }
                    }
                }
            }
        }
        if (!want && server != null && !_state.value.on) {
            nearby.withdraw()
            runCatching { server?.close() }
            server = null
            acceptJob?.cancel()
            _state.update { it.copy(port = 0) }
        }
    }

    /** Offers this app on the Wi-Fi again, with the Jam while it runs. */
    fun offer() {
        val port = _state.value.port
        if (port > 0) nearby.offer(port, who, device, _state.value.jam.takeIf { _state.value.on })
    }

    // Starting and ending

    fun start() {
        if (_state.value.on) return
        val jam = List(8) { ID_CHARS.random() }.joinToString("")
        _state.update { it.copy(on = true, jam = jam, control = false, guests = emptyList(), asking = emptyList()) }
        sentSignature = null
        listen(true)
        offer()
        loop = scope.launch {
            ensurePlayer()
            while (isActive && _state.value.on) {
                tick()
                delay(1_000)
            }
        }
    }

    /** Ends the Jam for everyone; the music plays on. */
    fun end() {
        if (!_state.value.on) return
        (guests + asking).forEach { it.line.finish(JamWire.bye(JamWire.Why.ENDED)) }
        guests.clear()
        asking.clear()
        loop?.cancel()
        loop = null
        tokens.clear()
        sentSignature = null
        sent = null
        _state.update { it.copy(on = false, jam = "", guests = emptyList(), asking = emptyList()) }
        offer()
    }

    fun setControl(on: Boolean) {
        _state.update { it.copy(control = on) }
        scheduleTick(force = true)
    }

    fun letIn(person: JamPerson) {
        val g = asking.firstOrNull { it.person.gid == person.gid } ?: return
        asking.remove(g)
        publishPeople()
        welcome(g)
    }

    fun refuse(person: JamPerson) {
        val g = asking.firstOrNull { it.person.gid == person.gid } ?: return
        asking.remove(g)
        publishPeople()
        g.line.finish(JamWire.bye(JamWire.Why.DECLINED))
    }

    fun remove(person: JamPerson) {
        val g = guests.firstOrNull { it.person.gid == person.gid } ?: return
        guests.remove(g)
        publishPeople()
        g.line.finish(JamWire.bye(JamWire.Why.REMOVED))
        scheduleTick(force = true)
    }

    /** Invites a device on this Wi-Fi: a short line to its Jam port with a one-time token. False when it can't be reached. */
    suspend fun invite(device: JamDevice): Boolean {
        val s = _state.value
        if (!s.on || s.port == 0 || device.address.isEmpty()) return false
        val line = runCatching { JamLine.open(device.address) }.getOrNull() ?: return false
        line.send(JamWire.invite(s.jam, who, this.device, s.port, token()))
        delay(800)
        line.close()
        return true
    }

    private fun token(): String {
        val now = SystemClock.uptimeMillis()
        tokens.entries.removeAll { now - it.value > JamWire.INVITE_MS }
        return List(16) { TOKEN_CHARS.random() }.joinToString("").also { tokens[it] = now }
    }

    // One line

    private suspend fun serve(line: JamLine) {
        var me: Guest? = null
        // Off the main thread: a busy screen must not stop the pings, or the guests drop off.
        val pinger = scope.launch(Dispatchers.Default) {
            while (isActive && line.isOpen) {
                delay(JamWire.PING_MS)
                if (SystemClock.uptimeMillis() - line.heardAt > JamWire.SILENT_MS) { line.close(); break }
                line.send(JamWire.ping())
            }
        }
        try {
            for (m in line.messages) {
                val t = m.optString("t")
                if (t == JamWire.PING) continue
                if (t == JamWire.BYE) break
                if (!t.startsWith("jam_")) continue
                val g = me?.takeIf { it in guests }
                when {
                    t == JamWire.INVITE -> { invitedBy(m, line.address); break }
                    t == JamWire.HELLO && me == null -> me = hello(line, m)
                    g == null -> Unit // nothing before it lets you in
                    t == JamWire.SEARCH -> if (g.search.take()) search(g, m) else nope(g, JamWire.Nope.SLOW)
                    t == JamWire.BROWSE -> if (g.search.take()) browse(g, m) else nope(g, JamWire.Nope.SLOW)
                    t == JamWire.ADD -> if (g.add.take()) add(g, m) else nope(g, JamWire.Nope.SLOW)
                    t == JamWire.COVER_GET -> if (g.cover.take()) cover(g, m.optString("id"))
                    t == JamWire.DO -> command(g, m)
                }
            }
        } catch (e: Exception) {
            Timber.tag(TAG).w(e, "Jam line failed")
        } finally {
            pinger.cancel()
            line.close()
            me?.let { gone ->
                if (guests.remove(gone) or asking.remove(gone)) {
                    publishPeople()
                    scheduleTick(force = true)
                }
            }
        }
    }

    private fun hello(line: JamLine, m: JSONObject): Guest? {
        fun bye(why: String): Guest? { line.finish(JamWire.bye(why)); return null }
        val h = JamWire.parseHello(m)
        if (h.version != JamWire.VERSION) return bye(JamWire.Why.VERSION)
        if (!_state.value.on) return bye(JamWire.Why.NO_JAM)
        if (guests.size >= JamWire.GUESTS_MAX) return bye(JamWire.Why.FULL)
        val g = Guest(JamPerson("g${nextGid++}", h.who, h.name, h.app), line)
        val at = h.invite?.let { tokens.remove(it) }
        if (at != null && SystemClock.uptimeMillis() - at < JamWire.INVITE_MS) {
            welcome(g)
            return g
        }
        asking += g
        publishPeople()
        line.send(JamWire.waitForHost())
        return g
    }

    private fun welcome(g: Guest) {
        if (!_state.value.on || !g.line.isOpen) return
        guests += g
        publishPeople()
        g.line.send(JamWire.welcome(_state.value.jam, who, g.person.gid, _state.value.control))
        scheduleTick(force = true)
    }

    private fun publishPeople() = _state.update { s ->
        s.copy(guests = guests.map { it.person }, asking = asking.map { it.person })
    }

    private fun invitedBy(m: JSONObject, from: String) {
        if (_state.value.on || m.optInt("v") != JamWire.VERSION) return
        val port = m.optInt("port").takeIf { it in 1..65535 } ?: return
        val token = m.optString("invite").takeIf { it.isNotEmpty() && it.length <= 64 } ?: return
        if (from.isEmpty()) return
        val address = if (from.contains(':')) "[${from.substringBefore('%')}]:$port" else "$from:$port"
        val device = JamDevice(
            key = "invite:$address",
            who = JamWire.clean(m.optString("host"), JamWire.MAX_WHO).ifBlank { "Someone" },
            device = JamWire.clean(m.optString("name"), JamWire.MAX_NAME),
            app = JamWire.clean(m.optString("app"), JamWire.MAX_APP),
            jam = JamWire.clean(m.optString("jam"), 40),
            address = address
        )
        _invites.tryEmit(InviteIn(device, device.jam.orEmpty(), token))
    }

    private fun nope(g: Guest, why: String, title: String? = null) = g.line.send(JamWire.nope(why, title))

    // What guests see

    private fun scheduleTick(force: Boolean = false) {
        if (!_state.value.on) return
        if (force) sentSignature = null
        tickJob?.cancel()
        tickJob = scope.launch {
            delay(TICK_DEBOUNCE_MS)
            tick()
        }
    }

    private suspend fun tick() {
        val s = _state.value
        if (!s.on) return
        val p = ensurePlayer() ?: return
        val people = listOf(JamPerson(JamUiState.HOST_GID, who, device, JamWire.APP)) + guests.map { it.person }
        val count = p.mediaItemCount
        val current = p.currentMediaItemIndex.takeIf { it in 0 until count }
        val timeline = p.currentTimeline
        val shuffle = p.shuffleModeEnabled
        val window = if (current == null || timeline.isEmpty) null else JamWire.window(
            current,
            prev = { i -> timeline.getPreviousWindowIndex(i, Player.REPEAT_MODE_OFF, shuffle).takeIf { it != C.INDEX_UNSET } },
            next = { i -> timeline.getNextWindowIndex(i, Player.REPEAT_MODE_OFF, shuffle).takeIf { it != C.INDEX_UNSET } }
        )
        val items = window?.places?.map { p.getMediaItemAt(it) }.orEmpty()
        val signature = items.joinToString(",") { it.mediaId + ":" + it.jamBy()?.gid.orEmpty() } + "@" + window?.index + "/" + count
        val queueChanged = signature != sentSignature
        if (queueChanged) rev++
        val tracks = tracksFor(items)
        // The Jam ended while the songs were looked up.
        if (!_state.value.on) return
        val song = window?.let { tracks.getOrNull(it.index - it.offset) }
        val state = JamWire.state(rev, p.isPlaying || p.playWhenReady && p.playbackState == Player.STATE_BUFFERING,
            p.currentPosition.coerceAtLeast(0), song, s.control, people)
        val queue = if (queueChanged && window != null) {
            sentSignature = signature
            sent = window
            JamWire.queue(rev, window.index, window.offset, count, tracks.zip(items.map { it.jamBy() }))
        } else null
        guests.toList().forEach { g ->
            g.line.send(state)
            queue?.let(g.line::send)
        }
    }

    // Songs as they travel, from the database where the phone has them, else from the queue item.

    private val trackCache = object : LinkedHashMap<String, RemoteTrack>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, RemoteTrack>?) = size > TRACK_CACHE_SIZE
    }

    private suspend fun tracksFor(items: List<MediaItem>): List<RemoteTrack> {
        val unknown = items.map { it.mediaId }.filter { it !in trackCache }.mapNotNull { it.toLongOrNull() }.distinct()
        if (unknown.isNotEmpty()) {
            val found = withContext(Dispatchers.IO) {
                runCatching { unknown.chunked(500).flatMap { musicDao.getSongsByIdsListSimple(it) } }.getOrDefault(emptyList())
            }
            found.forEach { trackCache[it.id.toString()] = it.track() }
        }
        return items.map { item ->
            trackCache[item.mediaId] ?: item.mediaMetadata.let { m ->
                RemoteTrack(item.mediaId, "", m.title?.toString().orEmpty(), m.artist?.toString().orEmpty(), m.albumTitle?.toString().orEmpty(), m.durationMs ?: 0L)
            }
        }
    }

    private fun SongEntity.track() = RemoteTrack(id.toString(), RemoteTrack.pathTail(filePath), title, artistName, albumName, duration)

    // The library, for searching: read again after a minute.

    private var library: List<SongEntity> = emptyList()
    private var libraryAt = 0L

    private suspend fun library(): List<SongEntity> {
        if (library.isEmpty() || SystemClock.uptimeMillis() - libraryAt > LIBRARY_MAX_AGE_MS) {
            library = withContext(Dispatchers.IO) { runCatching { musicDao.getAllSongsList() }.getOrDefault(emptyList()) }
            libraryAt = SystemClock.uptimeMillis()
        }
        return library
    }

    private suspend fun search(g: Guest, m: JSONObject) {
        val req = m.optInt("req")
        val q = JamWire.fold(m.optString("q").take(200)).trim()
        if (q.isEmpty()) { g.line.send(JamWire.results(req, emptyList(), emptyList(), emptyList())); return }
        val all = library()
        val (songs, albums, artists) = withContext(Dispatchers.Default) {
            val songs = all.asSequence()
                .filter { JamWire.fold(it.title + " " + it.artistName + " " + it.albumName).contains(q) }
                .take(JamWire.MAX_SONGS).map { it.track() }.toList()
            val albums = all.asSequence()
                .filter { JamWire.fold(it.albumName + " " + (it.albumArtist ?: it.artistName)).contains(q) }
                .distinctBy { it.albumId }.take(JamWire.MAX_ALBUMS)
                .map { JamAlbum(it.albumId.toString(), it.albumName, it.albumArtist?.takeIf { a -> a.isNotBlank() } ?: it.artistName) }.toList()
            val artists = all.asSequence().map { it.artistName }.filter { it.isNotBlank() && JamWire.fold(it).contains(q) }
                .distinct().take(JamWire.MAX_ARTISTS).toList()
            Triple(songs, albums, artists)
        }
        g.line.send(JamWire.results(req, songs, albums, artists))
    }

    private suspend fun browse(g: Guest, m: JSONObject) {
        val id = m.optString("id")
        val all = library()
        val songs = withContext(Dispatchers.Default) {
            when (m.optString("kind")) {
                "album" -> id.toLongOrNull()?.let { albumId ->
                    all.filter { it.albumId == albumId }.sortedWith(compareBy({ it.discNumber ?: 0 }, { it.trackNumber }, { it.title }))
                }.orEmpty()
                "artist" -> all.filter { it.artistName == id }.sortedWith(compareBy({ it.albumName }, { it.discNumber ?: 0 }, { it.trackNumber }))
                else -> emptyList()
            }.take(JamWire.MAX_SONGS).map { it.track() }
        }
        g.line.send(JamWire.results(m.optInt("req"), songs))
    }

    private suspend fun add(g: Guest, m: JSONObject) {
        val entity = if (m.has("id")) {
            m.optString("id").toLongOrNull()?.let { id -> withContext(Dispatchers.IO) { runCatching { musicDao.getSongByIdOnce(id) }.getOrNull() } }
        } else {
            match(m.optJSONObject("match") ?: JSONObject())
        }
        if (entity == null) {
            nope(g, JamWire.Nope.MISSING, m.optJSONObject("match")?.optString("ti")?.let { JamWire.clean(it, 200) })
            return
        }
        val p = ensurePlayer() ?: return
        val item = queueItem(entity, JamBy(g.person.gid, g.person.who))
        if (p.mediaItemCount == 0) {
            p.setMediaItem(item)
            p.prepare()
        } else {
            p.addMediaItem(userQueueBlockEnd(p), item)
        }
    }

    /** One of this phone's songs for a guest's song: by the end of its path, then by title and artist. */
    private suspend fun match(w: JSONObject): SongEntity? {
        val all = library()
        val track = RemoteTrack(
            "", RemoteTrack.pathTail(w.optString("p")), JamWire.clean(w.optString("ti"), 300), JamWire.clean(w.optString("ar"), 300),
            JamWire.clean(w.optString("al"), 300), w.optLong("d")
        )
        return withContext(Dispatchers.Default) {
            val byId = all.associateBy { it.id.toString() }
            val matcher = RemoteTrackMatcher(all.map { LocalCandidate(it.id.toString(), it.filePath, it.title, it.artistName, it.albumName, it.duration) })
            matcher.match(track)?.let { byId[it.id] }
        }
    }

    /** As a song you queued yourself (the block after the one that plays), marked with who added it. */
    private fun queueItem(entity: SongEntity, by: JamBy): MediaItem {
        val item = MediaItemBuilder.build(entity.toSong())
        val extras = Bundle(item.mediaMetadata.extras ?: Bundle()).apply {
            putBoolean(KEY_USER_QUEUE_ITEM, true)
            putString(KEY_JAM_BY, by.encode())
        }
        return item.buildUpon().setMediaMetadata(item.mediaMetadata.buildUpon().setExtras(extras).build()).build()
    }

    /** Just past the songs queued by hand that follow the playing song, as Add to queue does. */
    private fun userQueueBlockEnd(p: Player): Int {
        val current = p.currentMediaItemIndex
        val count = p.mediaItemCount
        if (current == C.INDEX_UNSET) return count
        var index = current + 1
        while (index < count && p.getMediaItemAt(index).isUserQueueItem()) index++
        return index
    }

    private fun command(g: Guest, m: JSONObject) {
        val p = player ?: return
        val control = _state.value.control
        when (val what = m.optString("do")) {
            JamWire.Do.REMOVE -> {
                val at = m.optInt("at", -1)
                val window = sent ?: return
                val place = window.placeAt(at) ?: return
                if (place == p.currentMediaItemIndex || place !in 0 until p.mediaItemCount) return
                val item = p.getMediaItemAt(place)
                if (item.mediaId != m.optString("id")) return
                if (!control && item.jamBy()?.gid != g.person.gid) { nope(g, JamWire.Nope.CONTROL); return }
                p.removeMediaItem(place)
            }
            else -> {
                if (!control) { nope(g, JamWire.Nope.CONTROL); return }
                when (what) {
                    JamWire.Do.PLAY -> {
                        if (p.playbackState == Player.STATE_IDLE) p.prepare()
                        p.play()
                    }
                    JamWire.Do.PAUSE -> p.pause()
                    JamWire.Do.NEXT -> if (p.hasNextMediaItem()) p.seekToNextMediaItem()
                    JamWire.Do.PREV -> if (p.currentPosition > RESTART_AFTER_MS || !p.hasPreviousMediaItem()) p.seekTo(0) else p.seekToPreviousMediaItem()
                    JamWire.Do.SEEK -> p.seekTo(m.optLong("pos").coerceAtLeast(0))
                }
            }
        }
        scheduleTick()
    }

    /** A cover of at most 160 px from the picture this phone has: only the bytes travel, never its address. */
    private suspend fun cover(g: Guest, id: String) {
        val entity = id.toLongOrNull()?.let { withContext(Dispatchers.IO) { runCatching { musicDao.getSongByIdOnce(it) }.getOrNull() } }
        if (entity == null) return
        val art = entity.albumArtUriString?.takeIf { it.isNotBlank() }
        val jpg = art?.let { model ->
            withContext(Dispatchers.IO) {
                runCatching {
                    val request = ImageRequest.Builder(context).data(model).size(JamWire.COVER_PX).allowHardware(false).build()
                    val result = context.imageLoader.execute(request) as? SuccessResult ?: return@runCatching null
                    val bitmap = (result.drawable as? BitmapDrawable)?.bitmap ?: return@runCatching null
                    val scaled = if (bitmap.width > JamWire.COVER_PX || bitmap.height > JamWire.COVER_PX) {
                        val f = JamWire.COVER_PX.toFloat() / maxOf(bitmap.width, bitmap.height)
                        Bitmap.createScaledBitmap(bitmap, (bitmap.width * f).toInt().coerceAtLeast(1), (bitmap.height * f).toInt().coerceAtLeast(1), true)
                    } else bitmap
                    val out = ByteArrayOutputStream()
                    scaled.compress(Bitmap.CompressFormat.JPEG, 80, out)
                    Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
                }.getOrNull()
            }
        }
        if (g in guests) g.line.send(JamWire.cover(id, jpg))
    }

    /** A controller to this app's own media session, so additions and commands go through the usual player. */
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
        const val TAG = "JamHost"
        const val ID_CHARS = "abcdefghijklmnopqrstuvwxyz0123456789"
        const val TOKEN_CHARS = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789"
        const val TICK_DEBOUNCE_MS = 150L
        const val TRACK_CACHE_SIZE = 600
        const val LIBRARY_MAX_AGE_MS = 60_000L
        const val RESTART_AFTER_MS = 3_000L
    }
}
