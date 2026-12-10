package com.lostf1sh.pixelplayeross.data.jam

import com.lostf1sh.pixelplayeross.data.remote.RemoteTrack
import org.json.JSONArray
import org.json.JSONObject
import java.text.Normalizer

/**
 * Mod: the Jam's language, as agreed with the SpotCopy sessions (SPOTCOPY-JAM-VOORSTEL.md, "Afspraken 2026-12-10"):
 * one JSON object per line over its own TCP port and mDNS service, never the remote player's line. A song travels as a
 * [RemoteTrack] (`{id,p,ti,ar,al,d}`) with the host's own id; never a server address, user, token, stream address or
 * content address.
 */
object JamWire {
    const val VERSION = 1
    const val SERVICE_TYPE = "_spotcopy-jam._tcp."
    const val APP = "pixelplayer"
    const val DEFAULT_PORT = 7766

    /** A line is read as bytes up to this and thrown away whole when longer, before anything parses it. */
    const val MAX_LINE = 64 * 1024
    const val PING_MS = 2_000L
    const val SILENT_MS = 12_000L
    const val GUESTS_MAX = 8
    /** An invite's token lets someone in once, for this long, for this Jam only. */
    const val INVITE_MS = 120_000L

    /** The window of the queue that travels, as with own_queue: songs before the one that plays and after it. */
    const val QUEUE_BEFORE = 20
    const val QUEUE_AFTER = 200
    const val MAX_SONGS = 50
    const val MAX_ALBUMS = 20
    const val MAX_ARTISTS = 20
    const val COVER_PX = 160

    const val MAX_WHO = 40
    const val MAX_NAME = 60
    const val MAX_APP = 30

    const val HELLO = "jam_hello"
    const val WAIT = "jam_wait"
    const val WELCOME = "jam_welcome"
    const val INVITE = "jam_invite"
    const val STATE = "jam_state"
    const val QUEUE = "jam_queue"
    const val SEARCH = "jam_search"
    const val BROWSE = "jam_browse"
    const val RESULTS = "jam_results"
    const val ADD = "jam_add"
    const val DO = "jam_do"
    const val NOPE = "jam_nope"
    const val COVER_GET = "jam_cover_get"
    const val COVER = "jam_cover"
    const val PING = "ping"
    const val BYE = "bye"

    /** Why a line ends, in the host's bye. */
    object Why {
        const val DECLINED = "declined"
        const val REMOVED = "removed"
        const val ENDED = "ended"
        const val FULL = "full"
        const val VERSION = "version"
        const val NO_JAM = "nojam"
    }

    /** Why the host would not do something, in its jam_nope. */
    object Nope {
        const val SLOW = "slow"
        const val MISSING = "missing"
        const val CONTROL = "control"
    }

    /** What a guest may ask in a jam_do. */
    object Do {
        const val PLAY = "play"
        const val PAUSE = "pause"
        const val NEXT = "next"
        const val PREV = "prev"
        const val SEEK = "seek"
        const val REMOVE = "remove"
    }

    fun ping(): JSONObject = JSONObject().put("t", PING)

    fun bye(why: String? = null): JSONObject = JSONObject().put("t", BYE).apply { why?.let { put("why", it) } }

    fun hello(name: String, who: String, invite: String? = null): JSONObject = JSONObject()
        .put("t", HELLO).put("v", VERSION).put("name", name).put("who", who).put("app", APP)
        .apply { if (!invite.isNullOrEmpty()) put("invite", invite) }

    fun waitForHost(): JSONObject = JSONObject().put("t", WAIT)

    fun welcome(jam: String, host: String, you: String, control: Boolean): JSONObject = JSONObject()
        .put("t", WELCOME).put("v", VERSION).put("jam", jam).put("host", host).put("you", you).put("control", control)

    fun invite(jam: String, host: String, name: String, port: Int, token: String): JSONObject = JSONObject()
        .put("t", INVITE).put("v", VERSION).put("jam", jam).put("host", host).put("name", name).put("app", APP)
        .put("port", port).put("invite", token)

    fun nope(why: String, title: String? = null): JSONObject =
        JSONObject().put("t", NOPE).put("why", why).apply { if (!title.isNullOrEmpty()) put("ti", title) }

    fun person(p: JamPerson): JSONObject =
        JSONObject().put("gid", p.gid).put("who", p.who).put("name", p.device).put("app", p.app)

    fun parsePerson(o: JSONObject) = JamPerson(
        o.optString("gid"), clean(o.optString("who"), MAX_WHO), clean(o.optString("name"), MAX_NAME), clean(o.optString("app"), MAX_APP)
    )

    fun by(by: JamBy): JSONObject = JSONObject().put("gid", by.gid).put("who", by.who)

    fun parseBy(o: JSONObject?): JamBy? =
        o?.optString("gid")?.takeIf { it.isNotEmpty() }?.let { JamBy(it, clean(o.optString("who"), MAX_WHO)) }

    fun state(rev: Long, playing: Boolean, positionMs: Long, song: RemoteTrack?, control: Boolean, people: List<JamPerson>): JSONObject =
        JSONObject().put("t", STATE).put("rev", rev).put("playing", playing).put("pos", positionMs).put("control", control)
            .put("people", JSONArray().apply { people.forEach { put(person(it)) } })
            .apply { song?.let { put("song", it.toJson()) } }

    fun queue(rev: Long, index: Int, offset: Int, total: Int, items: List<Pair<RemoteTrack, JamBy?>>): JSONObject =
        JSONObject().put("t", QUEUE).put("rev", rev).put("index", index).put("offset", offset).put("total", total)
            .put("items", JSONArray().apply {
                items.forEach { (track, by) -> put(track.toJson().apply { by?.let { put("by", by(it)) } }) }
            })

    fun results(req: Int, songs: List<RemoteTrack>, albums: List<JamAlbum>? = null, artists: List<String>? = null): JSONObject =
        JSONObject().put("t", RESULTS).put("req", req)
            .put("songs", JSONArray().apply { songs.take(MAX_SONGS).forEach { put(it.toJson()) } })
            .apply {
                albums?.let { list ->
                    put("albums", JSONArray().apply { list.take(MAX_ALBUMS).forEach { put(JSONObject().put("id", it.id).put("ti", it.title).put("ar", it.artist)) } })
                }
                artists?.let { list ->
                    put("artists", JSONArray().apply { list.take(MAX_ARTISTS).forEach { put(JSONObject().put("id", it).put("name", it)) } })
                }
            }

    fun cover(id: String, jpgBase64: String?): JSONObject =
        JSONObject().put("t", COVER).put("id", id).apply { if (!jpgBase64.isNullOrEmpty()) put("jpg", jpgBase64) }

    /** A guest's hello, with every text cut to its limit; anything else in it is ignored. */
    data class Hello(val version: Int, val who: String, val name: String, val app: String, val invite: String?)

    fun parseHello(m: JSONObject) = Hello(
        version = m.optInt("v", -1),
        who = clean(m.optString("who"), MAX_WHO).ifBlank { "Guest" },
        name = clean(m.optString("name"), MAX_NAME),
        app = clean(m.optString("app"), MAX_APP),
        invite = m.optString("invite").takeIf { it.isNotEmpty() && it.length <= 64 }
    )

    /** Text from someone on the Wi-Fi: no control characters, at most [max] characters. */
    fun clean(text: String, max: Int): String = text.filterNot { it.isISOControl() }.trim().take(max)

    /** For searching: lower case, without accents. */
    fun fold(text: String): String =
        Normalizer.normalize(text, Normalizer.Form.NFD).replace(MARKS, "").lowercase()

    private val MARKS = Regex("\\p{Mn}+")

    /** The host's name as the Jam is called: "Mark's Jam", "James' Jam". */
    fun jamTitle(who: String): String = if (who.endsWith("s")) "$who' Jam" else "$who's Jam"

    /**
     * The window of the queue around the song that plays, in the order it plays: up to [before] songs before it and
     * [after] after it. [prev] and [next] step through the play order (null at either end). [Window.places] are the
     * player's own indices, in that order, so a guest's "at" (an absolute place) finds the song again.
     */
    fun window(current: Int, prev: (Int) -> Int?, next: (Int) -> Int?, before: Int = QUEUE_BEFORE, after: Int = QUEUE_AFTER): Window {
        val back = ArrayList<Int>(before)
        var at = current
        var position = 0
        // Walking all the way back gives the absolute place of the song that plays; a guard stops a loop that repeats.
        while (position < MAX_WALK) {
            val p = prev(at) ?: break
            position++
            if (back.size < before) back += p
            at = p
        }
        val forward = ArrayList<Int>(after)
        at = current
        while (forward.size < after) {
            val n = next(at) ?: break
            forward += n
            at = n
        }
        val places = back.asReversed() + current + forward
        return Window(offset = position - back.size, index = position, places = places)
    }

    /** [places] are player indices; the first is at absolute place [offset], and [index] is the one that plays. */
    data class Window(val offset: Int, val index: Int, val places: List<Int>) {
        /** The player index at absolute place [at], or null when it is outside what was sent. */
        fun placeAt(at: Int): Int? = places.getOrNull(at - offset)
    }

    private const val MAX_WALK = 100_000
}

/** Who added a song to the Jam: the guest's id and name. Songs the host queued have nobody. */
data class JamBy(val gid: String, val who: String) {
    /** As kept in a queue item's extras. */
    fun encode(): String = "$gid\t$who"

    companion object {
        fun decode(value: String?): JamBy? {
            if (value.isNullOrEmpty() || '\t' !in value) return null
            return JamBy(value.substringBefore('\t'), value.substringAfter('\t'))
        }
    }
}

/** An album in the host's search results. */
data class JamAlbum(val id: String, val title: String, val artist: String)

/** At most [n] in any [ms]: a guest's search, add or cover requests. */
class JamBucket(private val n: Int, private val ms: Long, private val clock: () -> Long) {
    private val times = ArrayDeque<Long>()

    @Synchronized
    fun take(): Boolean {
        val now = clock()
        while (times.isNotEmpty() && now - times.first() >= ms) times.removeFirst()
        if (times.size >= n) return false
        times.addLast(now)
        return true
    }
}

/**
 * Splits bytes from someone on the Wi-Fi into lines: a line longer than [max] bytes is dropped whole, before it is ever
 * turned into text or parsed. Blank lines are skipped.
 */
class JamLineSplitter(private val max: Int = JamWire.MAX_LINE) {
    private val buffer = java.io.ByteArrayOutputStream()
    private var dropping = false

    /** How many lines were too long so far. */
    var dropped = 0
        private set

    /** Feeds one byte; returns a whole line when [b] ends one that is kept. */
    fun push(b: Int): String? {
        if (b != '\n'.code) {
            if (!dropping) {
                buffer.write(b)
                if (buffer.size() > max) {
                    dropping = true
                    buffer.reset()
                }
            }
            return null
        }
        if (dropping) {
            dropping = false
            dropped++
            return null
        }
        val text = buffer.toString(Charsets.UTF_8.name())
        buffer.reset()
        return text.takeIf { it.isNotBlank() }
    }
}
