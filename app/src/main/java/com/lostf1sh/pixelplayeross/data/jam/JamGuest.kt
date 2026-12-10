package com.lostf1sh.pixelplayeross.data.jam

import android.content.Context
import android.net.Uri
import android.os.SystemClock
import com.lostf1sh.pixelplayeross.data.remote.RemoteTrack
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CompletableDeferred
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
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Mod: this phone as a guest in someone else's Jam (SPOTCOPY-JAM-VOORSTEL.md): joining, what the host plays and its
 * queue with who added what, searching the host's music and adding to it. The host decides: playing, pausing and
 * skipping only go when it lets guests control playback; taking out a song only for your own additions otherwise.
 */
@Singleton
class JamGuest @Inject constructor(@ApplicationContext private val context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    data class State(
        /** The Jam asked to join, while its host decides. */
        val waitingFor: JamDevice? = null,
        /** The host's name once let in; null when not in a Jam. */
        val host: String? = null,
        val you: String = "",
        val control: Boolean = false,
        val playing: Boolean = false,
        val positionMs: Long = 0,
        /** When [positionMs] was read, by the elapsed-realtime clock. */
        val readAt: Long = 0,
        val song: RemoteTrack? = null,
        val people: List<JamPerson> = emptyList(),
        /** The host's queue around what plays; [index] is the song playing, as a place in [queue]. */
        val queue: List<RemoteTrack> = emptyList(),
        val by: List<JamBy?> = emptyList(),
        val index: Int = -1,
        /** The absolute place of [queue]'s first song in the host's queue. */
        val offset: Int = 0,
    ) {
        val inJam: Boolean get() = host != null

        /** Where the song is now: the host's last word plus the time since, while it plays; never past its end. */
        fun positionAt(time: Long): Long {
            val at = positionMs + if (playing) (time - readAt).coerceAtLeast(0) else 0
            val d = song?.durationMs ?: 0
            return if (d > 0) at.coerceAtMost(d) else at
        }

        /** Whether this guest may take out the song at [i] in [queue]: one of its own, or any when it may control. */
        fun canRemove(i: Int): Boolean = i > index && i in queue.indices && (control || by.getOrNull(i)?.gid == you)
    }

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    /**
     * Called on the main thread when joining or leaving, a new song, playing or paused, or a jump in the position: the
     * media session tells Android again (the notification, the lock screen), as for a followed speaker.
     */
    var onChanged: (() -> Unit)? = null

    /** A song of this phone's own was picked while a guest (played from a list): it goes to the Jam instead, by media id. */
    var onOwnPick: ((String) -> Unit)? = null

    init {
        var told: State? = null
        scope.launch {
            _state.collect { now ->
                val before = told
                val jumped = before != null && kotlin.math.abs(now.positionAt(now.readAt) - before.positionAt(now.readAt)) > POSITION_JUMP_MS
                if (before == null || before.inJam != now.inJam || before.song?.id != now.song?.id || before.playing != now.playing || jumped) {
                    told = now
                    onChanged?.invoke()
                } else if (now.inJam) {
                    told = now
                }
            }
        }
    }

    /** Covers the host sent, by its song id, as small files here. */
    private val _covers = MutableStateFlow<Map<String, Uri>>(emptyMap())
    val covers: StateFlow<Map<String, Uri>> = _covers.asStateFlow()

    /** Something to tell the user. */
    sealed interface Event {
        /** The Jam ended for this phone: [why] is the host's reason, or null when the line was lost. */
        data class Out(val who: String?, val why: String?) : Event
        data class Nope(val who: String?, val why: String, val title: String?) : Event
        data class CantReach(val who: String) : Event
    }

    private val _events = MutableSharedFlow<Event>(extraBufferCapacity = 8)
    val events: SharedFlow<Event> = _events.asSharedFlow()

    private var line: JamLine? = null
    private var jobs = listOf<Job>()
    private var req = 0
    private val answers = HashMap<Int, CompletableDeferred<JSONObject>>()
    private val askedCovers = HashSet<String>()
    private val wantedCovers = LinkedHashSet<String>()

    /** Asks to join [device]'s Jam; with an [invite] token it lets this phone in at once. */
    fun join(device: JamDevice, who: String, name: String, invite: String? = null) {
        if (_state.value.inJam || _state.value.waitingFor != null) leave()
        _state.value = State(waitingFor = device)
        scope.launch {
            val opened = runCatching { JamLine.open(device.address) }.getOrNull()
            if (opened == null) {
                if (_state.value.waitingFor?.key == device.key) _state.value = State()
                _events.tryEmit(Event.CantReach(device.who))
                return@launch
            }
            // Cancelled or asked another one meanwhile.
            if (_state.value.waitingFor?.key != device.key) { opened.close(); return@launch }
            line = opened
            opened.send(JamWire.hello(name, who, invite))
            jobs = listOf(
                scope.launch {
                    for (m in opened.messages) handle(device, m)
                    if (line === opened) out(null)
                },
                // Off the main thread: a busy screen must not stop the pings, or the host lets this phone go.
                scope.launch(Dispatchers.Default) {
                    while (isActive && opened.isOpen) {
                        delay(JamWire.PING_MS)
                        if (SystemClock.uptimeMillis() - opened.heardAt > JamWire.SILENT_MS) { opened.close(); break }
                        opened.send(JamWire.ping())
                    }
                },
                scope.launch {
                    while (isActive && opened.isOpen) {
                        delay(COVER_EVERY_MS)
                        askCover()
                    }
                },
            )
        }
    }

    /** Out of the Jam, or no longer asking: the host's music plays on there. */
    fun leave() {
        line?.finish(JamWire.bye())
        reset()
    }

    private fun reset() {
        jobs.forEach { it.cancel() }
        jobs = emptyList()
        line = null
        answers.values.forEach { it.cancel() }
        answers.clear()
        wantedCovers.clear()
        _state.value = State()
    }

    private fun out(why: String?) {
        val s = _state.value
        val who = s.host ?: s.waitingFor?.who
        line?.close()
        reset()
        _events.tryEmit(Event.Out(who, why))
    }

    private fun handle(device: JamDevice, m: JSONObject) {
        when (m.optString("t")) {
            JamWire.WAIT -> _state.update { it.copy(waitingFor = device) }
            JamWire.WELCOME -> {
                if (m.optInt("v", JamWire.VERSION) != JamWire.VERSION) { line?.close(); return }
                _state.update {
                    it.copy(
                        waitingFor = null,
                        host = JamWire.clean(m.optString("host"), JamWire.MAX_WHO).ifBlank { device.who },
                        you = m.optString("you"),
                        control = m.optBoolean("control")
                    )
                }
            }
            JamWire.STATE -> {
                if (!_state.value.inJam) return
                val song = m.optJSONObject("song")?.let(RemoteTrack::fromJson)
                val people = m.optJSONArray("people")?.let { a -> List(a.length()) { JamWire.parsePerson(a.getJSONObject(it)) } }
                _state.update {
                    it.copy(
                        playing = m.optBoolean("playing"),
                        positionMs = m.optLong("pos").coerceAtLeast(0),
                        readAt = SystemClock.elapsedRealtime(),
                        control = m.optBoolean("control"),
                        song = song,
                        people = people ?: it.people
                    )
                }
                song?.let { want(it.id) }
            }
            JamWire.QUEUE -> {
                if (!_state.value.inJam) return
                val items = m.optJSONArray("items") ?: JSONArray()
                val list = List(items.length()) { items.getJSONObject(it) }
                val offset = m.optInt("offset")
                _state.update {
                    it.copy(
                        queue = list.map(RemoteTrack::fromJson),
                        by = list.map { o -> JamWire.parseBy(o.optJSONObject("by")) },
                        // SpotCopy sends what plays first (index 0, offset 0), the others 20 songs back: always index - offset.
                        index = m.optInt("index") - offset,
                        offset = offset
                    )
                }
                list.forEach { want(it.optString("id")) }
            }
            JamWire.RESULTS -> answers.remove(m.optInt("req"))?.complete(m)
            JamWire.COVER -> saveCover(m.optString("id"), m.optString("jpg"))
            JamWire.NOPE -> _events.tryEmit(Event.Nope(_state.value.host, m.optString("why"), m.optString("ti").takeIf { it.isNotBlank() }))
            JamWire.BYE -> out(m.optString("why").ifBlank { JamWire.Why.ENDED })
        }
    }

    private fun want(id: String) {
        if (id.isNotEmpty() && id !in _covers.value && id !in askedCovers) wantedCovers += id
    }

    /** One cover at a time, a few a second, as the host allows. */
    private fun askCover() {
        val id = wantedCovers.firstOrNull() ?: return
        wantedCovers.remove(id)
        askedCovers += id
        line?.send(JSONObject().put("t", JamWire.COVER_GET).put("id", id))
    }

    private fun saveCover(id: String, jpg: String) {
        if (id.isEmpty() || jpg.isEmpty() || jpg.length > JamWire.MAX_LINE) return
        scope.launch(Dispatchers.IO) {
            val bytes = runCatching { android.util.Base64.decode(jpg, android.util.Base64.DEFAULT) }.getOrNull() ?: return@launch
            val dir = File(context.cacheDir, "jam").apply { mkdirs() }
            val file = File(dir, "${id.hashCode().toUInt()}_${bytes.size}.jpg")
            runCatching { file.writeBytes(bytes) }.onFailure { return@launch }
            withContext(Dispatchers.Main) { _covers.update { it + (id to Uri.fromFile(file)) } }
        }
    }

    /** Songs, albums and artists in the host's music, or null when it does not answer. */
    suspend fun search(q: String): JSONObject? = ask(JSONObject().put("t", JamWire.SEARCH).put("q", q))

    /** The songs of one of the host's albums or artists. */
    suspend fun browse(kind: String, id: String): JSONObject? =
        ask(JSONObject().put("t", JamWire.BROWSE).put("kind", kind).put("id", id))

    private suspend fun ask(message: JSONObject): JSONObject? {
        val l = line ?: return null
        if (!_state.value.inJam) return null
        val n = ++req
        val answer = CompletableDeferred<JSONObject>()
        answers[n] = answer
        l.send(message.put("req", n))
        val m = withTimeoutOrNull(ANSWER_MS) { answer.await() }
        if (m == null) answers.remove(n)
        return m?.also { r -> r.optJSONArray("songs")?.let { a -> for (i in 0 until a.length()) want(a.getJSONObject(i).optString("id")) } }
    }

    /** Adds one of the host's songs, by the host's id. */
    fun addById(id: String): Boolean {
        if (!_state.value.inJam) return false
        return line?.send(JSONObject().put("t", JamWire.ADD).put("id", id)) == true
    }

    /** Adds one of this phone's songs: the host looks it up in its own music (by the end of its path, then the tags). */
    fun addMatch(track: RemoteTrack): Boolean {
        if (!_state.value.inJam) return false
        val match = JSONObject().put("ti", track.title).put("ar", track.artist).put("al", track.album)
            .put("d", track.durationMs).put("p", track.pathTail)
        return line?.send(JSONObject().put("t", JamWire.ADD).put("match", match)) == true
    }

    /** Takes the song at [i] of the queue out, when [State.canRemove] allows. */
    fun remove(i: Int): Boolean {
        val s = _state.value
        val song = s.queue.getOrNull(i) ?: return false
        if (!s.canRemove(i)) return false
        return line?.send(JSONObject().put("t", JamWire.DO).put("do", JamWire.Do.REMOVE).put("at", s.offset + i).put("id", song.id)) == true
    }

    /** Play, pause, next, previous or seek on the host, when it lets guests control playback. The screen shows it at once. */
    fun command(what: String, positionMs: Long? = null): Boolean {
        val s = _state.value
        if (!s.inJam) return false
        if (!s.control) {
            _events.tryEmit(Event.Nope(s.host, JamWire.Nope.CONTROL, null))
            return false
        }
        line?.send(JSONObject().put("t", JamWire.DO).put("do", what).apply { positionMs?.let { put("pos", it) } })
        val now = SystemClock.elapsedRealtime()
        when (what) {
            JamWire.Do.PLAY, JamWire.Do.PAUSE -> _state.update { it.copy(playing = what == JamWire.Do.PLAY, positionMs = it.positionAt(now), readAt = now) }
            JamWire.Do.SEEK -> _state.update { it.copy(positionMs = positionMs ?: 0, readAt = now) }
        }
        return true
    }

    private companion object {
        const val COVER_EVERY_MS = 250L
        const val ANSWER_MS = 5_000L
        const val POSITION_JUMP_MS = 2_500L
    }
}
