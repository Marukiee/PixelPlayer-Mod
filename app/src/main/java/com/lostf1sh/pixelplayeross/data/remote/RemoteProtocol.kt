package com.lostf1sh.pixelplayeross.data.remote

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * The language between a phone that controls (the controller) and a phone that plays (the player).
 *
 * One JSON object per line. The controller keeps the queue and sends what the player should play; the player plays its
 * own copy of each file and reports where it is. Songs travel as a [RemoteTrack]: a few path segments plus the tags,
 * never a media id, because each phone numbers its songs in its own way.
 */
object RemoteProtocol {
    const val VERSION = 1

    /** The Bluetooth service PixelPlayer listens on as a remote player. Fixed, so every copy of the app finds the others. */
    val SERVICE_UUID: UUID = UUID.fromString("6f0c6a52-8d1e-4b0e-9f3a-2c7d1e5b9a41")
    const val SERVICE_NAME = "PixelPlayer remote player"

    // Message types.
    const val HELLO = "hello"
    const val QUEUE = "queue"
    const val JUMP = "jump"
    const val PLAY = "play"
    const val PAUSE = "pause"
    const val SEEK = "seek"
    const val VOLUME = "volume"
    const val PING = "ping"
    const val STATE = "state"
    const val QUEUED = "queued"
    const val BYE = "bye"
    /** The player's system would not go as loud as asked: Android's hearing warning waits on its screen. */
    const val VOLUME_HELD = "volume_held"

    /*
     * Mod (Mark, 2026-12-10): the player's own music, so a controller that only looks (the Mac's Connect, another phone)
     * sees what the phone plays by itself and can change that queue. A player that can do this says "own" in the caps
     * of its hello; older apps ignore these messages and fields. Indices count from 0 in the player's whole queue.
     */
    /** Player to controller: a window of the player's own queue, sent on hello, when it changes and on [OWN_GET]. */
    const val OWN_QUEUE = "own_queue"
    /** Controller to player: send [OWN_QUEUE] now. */
    const val OWN_GET = "own_get"
    /** Controller to player: a change to the player's own queue (see [OwnCommand]). */
    const val OWN = "own"
    const val CAP_OWN = "own"
    /** Mod: field of the player's hello with the Navidrome address, for a paired Bluetooth controller only. */
    const val SERVER = "server"
    private const val MAX_ADDRESS = 300
    private const val MAX_USER = 100

    /**
     * Mod: the `server` field of the player's hello, so the address is typed in once for all apps. Only the login
     * address, the user name and, when set, the home address for the speakers and the https cover address.
     * Never a password, token, salt or cookie, and never an address with a login, query or fragment in it.
     * Null when the address or the user name does not pass.
     */
    fun serverInfo(url: String?, user: String?, home: String?, cover: String?): JSONObject? {
        val login = cleanAddress(url, httpsOnly = false) ?: return null
        val name = user?.trim().orEmpty()
        if (name.isEmpty() || name.length > MAX_USER || name.any { it.isISOControl() }) return null
        return JSONObject().put("url", login).put("user", name).apply {
            cleanAddress(home, httpsOnly = false)?.let { put("home", it) }
            cleanAddress(cover, httpsOnly = true)?.let { put("cover", it) }
        }
    }

    private fun cleanAddress(raw: String?, httpsOnly: Boolean): String? {
        val address = raw?.trim()?.trimEnd('/').orEmpty()
        if (address.isEmpty() || address.length > MAX_ADDRESS) return null
        if (address.any { it.isWhitespace() || it.isISOControl() } || '@' in address) return null
        val parsed = address.toHttpUrlOrNull() ?: return null
        if (httpsOnly && !parsed.isHttps) return null
        if (parsed.username.isNotEmpty() || parsed.password.isNotEmpty()) return null
        if (parsed.query != null || parsed.fragment != null) return null
        return address
    }

    fun hello(name: String, role: String, caps: List<String> = emptyList()): JSONObject =
        JSONObject().put("t", HELLO).put("v", VERSION).put("name", name).put("role", role)
            .apply { if (caps.isNotEmpty()) put("caps", JSONArray(caps)) }

    /**
     * The window of the own queue: [items] are the songs from [offset] on, of [total]; [index] plays. [by] says who added
     * each song to a Jam this phone hosts (agreement 8), so a Mac that looks shows their letter; nothing for the others.
     */
    fun ownQueue(
        rev: Long, index: Int, offset: Int, total: Int, items: List<RemoteTrack>,
        by: List<com.lostf1sh.pixelplayeross.data.jam.JamBy?> = emptyList()
    ): JSONObject = JSONObject()
        .put("t", OWN_QUEUE)
        .put("rev", rev)
        .put("index", index)
        .put("offset", offset)
        .put("total", total)
        .put("items", JSONArray().apply {
            items.forEachIndexed { i, track ->
                put(track.toJson().apply { by.getOrNull(i)?.let { put("by", com.lostf1sh.pixelplayeross.data.jam.JamWire.by(it)) } })
            }
        })

    fun ownGet(): JSONObject = JSONObject().put("t", OWN_GET)

    /** A change to the player's own queue; [id] and [index] name the song (the occurrence of [id] nearest [index]). */
    fun own(command: String, id: String? = null, index: Int = -1, to: Int = -1): JSONObject = JSONObject()
        .put("t", OWN).put("do", command)
        .apply {
            if (id != null) put("id", id)
            if (index >= 0) put("index", index)
            if (to >= 0) put("to", to)
        }

    fun queue(qid: Long, items: List<RemoteTrack>, index: Int, positionMs: Long, play: Boolean): JSONObject =
        JSONObject()
            .put("t", QUEUE)
            .put("qid", qid)
            .put("items", JSONArray().apply { items.forEach { put(it.toJson()) } })
            .put("index", index)
            .put("pos", positionMs)
            .put("play", play)

    /** Moves to the song with this id, the one nearest to [index] in the last queue. */
    fun jump(qid: Long, id: String, index: Int, positionMs: Long, play: Boolean): JSONObject =
        JSONObject().put("t", JUMP).put("qid", qid).put("id", id).put("index", index).put("pos", positionMs).put("play", play)

    fun play(): JSONObject = JSONObject().put("t", PLAY)
    fun pause(): JSONObject = JSONObject().put("t", PAUSE)
    fun seek(positionMs: Long): JSONObject = JSONObject().put("t", SEEK).put("pos", positionMs)
    fun volume(percent: Int): JSONObject = JSONObject().put("t", VOLUME).put("v", percent)
    fun ping(): JSONObject = JSONObject().put("t", PING)
    fun bye(): JSONObject = JSONObject().put("t", BYE)
    fun volumeHeld(): JSONObject = JSONObject().put("t", VOLUME_HELD)

    fun state(state: RemotePlayerState, own: JSONObject? = null): JSONObject = JSONObject()
        .put("t", STATE)
        .put("qid", state.queueId)
        .put("id", state.currentId ?: JSONObject.NULL)
        .put("foreign", state.foreign)
        .put("pos", state.positionMs)
        .put("dur", state.durationMs)
        .put("play", state.playWhenReady)
        .put("playing", state.isPlaying)
        .put("vol", state.volumePercent)
        .put("steps", state.volumeSteps)
        .apply { if (own != null) put("own", own) }

    /** The "own" field of a state: what the player plays by itself, where in its own queue, and that queue's revision. */
    fun ownNow(rev: Long, index: Int, song: RemoteTrack): JSONObject =
        JSONObject().put("rev", rev).put("index", index).put("song", song.toJson())

    fun queued(qid: Long, missing: List<String>, found: Int): JSONObject =
        JSONObject().put("t", QUEUED).put("qid", qid).put("missing", JSONArray(missing)).put("found", found)

    fun parseState(json: JSONObject) = RemotePlayerState(
        queueId = json.optLong("qid", 0L),
        currentId = json.optString("id").takeIf { !json.isNull("id") && it.isNotEmpty() },
        foreign = json.optBoolean("foreign", false),
        positionMs = json.optLong("pos", 0L),
        durationMs = json.optLong("dur", 0L),
        playWhenReady = json.optBoolean("play", false),
        isPlaying = json.optBoolean("playing", false),
        volumePercent = json.optInt("vol", -1).takeIf { it >= 0 },
        volumeSteps = json.optInt("steps", 0)
    )
}

/** The changes a controller can ask of the player's own queue, as the "do" of an [RemoteProtocol.OWN] message. */
object OwnCommand {
    /** Play the song [id]/[index] from its start. */
    const val JUMP = "jump"
    const val NEXT = "next"
    /** Back to the start of the song after 3 s, else the song before. */
    const val PREVIOUS = "prev"
    /** Move the song [id]/[index] to "to"; both after the song that plays. */
    const val MOVE = "move"
    /** Take the song [id]/[index] out; never the one that plays. */
    const val REMOVE = "remove"
    /** Move the song [id]/[index] to right after the one that plays. */
    const val PLAY_NEXT = "playnext"
    /** Everything after the song that plays out. */
    const val CLEAR = "clear"
}

/** What the player reports, about once a second and on every change. */
data class RemotePlayerState(
    /** The queue this song belongs to; 0 before the controller sent one. */
    val queueId: Long,
    /** The controller's id of the song that plays, or null when nothing of the controller's queue plays. */
    val currentId: String?,
    /** Something else plays: picked on the player itself. */
    val foreign: Boolean,
    val positionMs: Long,
    val durationMs: Long,
    val playWhenReady: Boolean,
    val isPlaying: Boolean,
    /** The player's media volume, 0 to 100. */
    val volumePercent: Int?,
    /** How many steps the player's volume has, so a volume key moves it one step. */
    val volumeSteps: Int = 0
)

/**
 * A song as it travels: the controller's own id for it, the last folders and the file name, and the tags.
 * Both phones hold the same music folder (Syncthing), but each may keep it in another place, so only the
 * end of the path counts.
 */
data class RemoteTrack(
    val id: String,
    /** The last [PATH_SEGMENTS] segments of the file path, or empty for a song that is not a file (a server song). */
    val pathTail: String,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long
) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", id)
        .put("p", pathTail)
        .put("ti", title)
        .put("ar", artist)
        .put("al", album)
        .put("d", durationMs)

    companion object {
        const val PATH_SEGMENTS = 3

        fun fromJson(json: JSONObject) = RemoteTrack(
            id = json.optString("id"),
            pathTail = json.optString("p"),
            title = json.optString("ti"),
            artist = json.optString("ar"),
            album = json.optString("al"),
            durationMs = json.optLong("d", 0L)
        )

        /** The end of a file path that both phones share: artist, album and file, without the folder Syncthing lives in. */
        fun pathTail(path: String?, segments: Int = PATH_SEGMENTS): String {
            if (path.isNullOrBlank() || path.contains("://")) return ""
            return path.replace('\\', '/').split('/').filter { it.isNotEmpty() }.takeLast(segments).joinToString("/")
        }
    }
}
