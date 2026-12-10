package com.lostf1sh.pixelplayeross.data.jam

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ProcessLifecycleOwner
import com.lostf1sh.pixelplayeross.R
import com.lostf1sh.pixelplayeross.data.database.MusicDao
import com.lostf1sh.pixelplayeross.data.database.toSong
import com.lostf1sh.pixelplayeross.data.remote.RemotePlayerHost
import com.lostf1sh.pixelplayeross.data.remote.RemoteTrack
import com.lostf1sh.pixelplayeross.data.remote.RemoteTransport
import com.lostf1sh.pixelplayeross.data.sonos.SonosController
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Mod: the Jam on this phone, as host ([JamHost]) or guest ([JamGuest]), with the apps nearby ([JamNearby]) and the
 * card that asks something. The rules agreed with SpotCopy (agreement 8): a controller that plays its own queue here (a
 * takeover) and hosting a Jam exclude each other, so a takeover ends the Jam and Start a Jam is grey meanwhile; following
 * someone else's music (a Sonos speaker, or another Jam) is not your queue to share either.
 */
@Singleton
class JamController @Inject constructor(
    @ApplicationContext private val context: Context,
    private val host: JamHost,
    private val guest: JamGuest,
    private val nearby: JamNearby,
    private val remotePlayerHost: RemotePlayerHost,
    private val sonos: SonosController,
    private val musicDao: MusicDao,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val main = Handler(Looper.getMainLooper())

    /** What only this class keeps: invites just sent, the invite card, and the debug demo. */
    private data class Local(
        val invited: Set<String> = emptySet(),
        val invite: JamHost.InviteIn? = null,
        val demo: JamUiState? = null,
        /** Connect or the Jam sheet is open: they show who knocks themselves, so the card at the top waits. */
        val panelOpen: Boolean = false,
        /** The name you picked for Jams; empty for the device's name. */
        val name: String = "",
        val editingName: Boolean = false,
    )

    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private val local = MutableStateFlow(Local(name = prefs.getString(KEY_NAME, null).orEmpty()))

    /** The device's own name, as the other apps show it under yours. */
    private val deviceName: String get() = RemoteTransport.ownName(context).take(JamWire.MAX_NAME)

    /**
     * The name this phone shows in a Jam: the one you picked, else the device's; never the Navidrome user (agreement 3),
     * as it goes to everyone on the Wi-Fi.
     */
    val me: String get() = local.value.name.ifBlank { RemoteTransport.ownName(context) }.take(JamWire.MAX_WHO)

    /** Opens or closes the question for your name in Jams. */
    fun editName(open: Boolean) = local.update { it.copy(editingName = open) }

    /** The name you picked for Jams, or empty when the device's name is used. */
    val pickedName: String get() = local.value.name

    /** Picks the name shown in Jams (blank for the device's name): others see it from the next Jam or the next second. */
    fun setName(name: String) {
        val clean = JamWire.clean(name, JamWire.MAX_WHO)
        prefs.edit().putString(KEY_NAME, clean).apply()
        local.update { it.copy(name = clean) }
        host.who = me
        host.offer()
    }

    /** Hosts whose invites you put off with Not now, until the app starts again (agreement 5). */
    private val muted = HashSet<String>()

    private val blocked: StateFlow<String?> = combine(remotePlayerHost.controllerName, sonos.followed, guest.state) { controller, followed, g ->
        when {
            controller != null -> context.getString(R.string.jam_blocked_takeover, controller)
            followed != null -> context.getString(R.string.jam_blocked_follow, followed.group.displayName)
            g.inJam -> context.getString(R.string.jam_blocked_follow, context.getString(R.string.jam_title, g.host))
            else -> null
        }
    }.stateIn(scope, SharingStarted.Eagerly, null)

    val state: StateFlow<JamUiState> = combine(host.state, guest.state, nearby.devices, local, blocked) { h, g, devices, l, why ->
        l.demo ?: JamUiState(
            hosting = h.on,
            hostName = g.host,
            me = me,
            people = when {
                h.on -> listOf(JamPerson(JamUiState.HOST_GID, me, deviceName, JamWire.APP)) + h.guests
                g.inJam -> g.people
                else -> emptyList()
            },
            you = g.you.takeIf { g.inJam },
            nearby = devices,
            invited = l.invited,
            waitingFor = g.waitingFor?.key,
            control = if (h.on) h.control else g.control,
            ask = h.asking.firstOrNull()?.takeIf { !l.panelOpen }?.let { JamAsk.Join(it) } ?: l.invite?.let { JamAsk.Invite(it.from) },
            asking = h.asking,
            editingName = l.editingName,
            startBlocked = why.takeIf { !h.on },
        )
    }.stateIn(scope, SharingStarted.Eagerly, JamUiState(me = me))

    init {
        host.who = me
        host.device = deviceName
        main.post {
            ProcessLifecycleOwner.get().lifecycle.addObserver(LifecycleEventObserver { _, event ->
                when (event) {
                    // Listens (and offers itself) while the app is in front; a Jam you host keeps it on.
                    Lifecycle.Event.ON_START -> host.listen(true, debugPort ?: JamWire.DEFAULT_PORT)
                    Lifecycle.Event.ON_STOP -> host.listen(false)
                    else -> Unit
                }
            })
        }
        // A takeover, or starting to follow a speaker, ends the Jam you host: its queue is no longer yours.
        scope.launch { blocked.collect { if (it != null && host.state.value.on) { host.end(); toast(it) } } }
        scope.launch {
            host.invites.collect { invite ->
                val key = invite.from.who + "|" + invite.from.device
                if (host.state.value.on || guest.state.value.inJam || guest.state.value.waitingFor != null) return@collect
                if (local.value.invite != null || key in muted) return@collect
                local.update { it.copy(invite = invite) }
                // An invite nobody answers goes away with its token.
                launch {
                    delay(JamWire.INVITE_MS)
                    local.update { if (it.invite?.token == invite.token) it.copy(invite = null) else it }
                }
            }
        }
        scope.launch { guest.events.collect(::tell) }
        // A song of your own picked while a guest (from a list, an album) goes into the Jam, as Add to queue does.
        guest.onOwnPick = { mediaId ->
            scope.launch {
                val song = mediaId.toLongOrNull()?.let { id ->
                    withContext(Dispatchers.IO) { runCatching { musicDao.getSongByIdOnce(id) }.getOrNull() }
                }?.toSong()
                if (song != null) addToJam(song.asJamMatch())
            }
        }
    }

    // The host's side

    fun start() {
        state.value.startBlocked?.let { toast(it); return }
        if (guest.state.value.waitingFor != null) guest.leave()
        local.update { it.copy(demo = null) }
        host.start()
    }

    fun end() {
        local.update { it.copy(invited = emptySet(), demo = null) }
        host.end()
    }

    fun invite(device: JamDevice) {
        local.update { it.copy(invited = it.invited + device.key) }
        scope.launch {
            launch {
                delay(JamWire.INVITE_MS)
                local.update { it.copy(invited = it.invited - device.key) }
            }
            if (!host.invite(device)) {
                local.update { it.copy(invited = it.invited - device.key) }
                toast(context.getString(R.string.jam_cant_reach, device.who))
            }
        }
    }

    fun letIn(person: JamPerson) = host.letIn(person)

    /** No to the person the card asks about. */
    fun refuse() {
        (state.value.ask as? JamAsk.Join)?.let { host.refuse(it.person) }
    }

    fun refuse(person: JamPerson) = host.refuse(person)

    fun remove(person: JamPerson) = host.remove(person)

    fun setControl(on: Boolean) = host.setControl(on)

    // The guest's side

    fun join(device: JamDevice) {
        // Hosting a Jam, your queue is the Jam's: end it first to join another.
        if (host.state.value.on) return
        local.update { it.copy(demo = null) }
        guest.join(device, me, deviceName)
    }

    fun cancelJoin() = guest.leave()

    fun leave() {
        local.update { it.copy(demo = null) }
        guest.leave()
    }

    fun acceptInvite() {
        val invite = local.value.invite ?: return
        local.update { it.copy(invite = null) }
        guest.join(invite.from, me, deviceName, invite.token)
    }

    fun declineInvite() {
        val invite = local.value.invite ?: return
        muted += invite.from.who + "|" + invite.from.device
        local.update { it.copy(invite = null) }
    }

    /** When the host last said it doesn't have a song, by the uptime clock. */
    private var missingAt = 0L

    /**
     * Adds one of this phone's songs to the Jam it is a guest in; false when it is in none. "Added" waits a moment, so a
     * host that doesn't have the song says so instead of the two contradicting each other.
     */
    fun addToJam(track: RemoteTrack): Boolean {
        if (!guest.addMatch(track)) return false
        val sentAt = android.os.SystemClock.uptimeMillis()
        val host = guest.state.value.host
        scope.launch {
            delay(ADDED_WAIT_MS)
            if (missingAt < sentAt) toast(context.getString(R.string.jam_added, context.getString(R.string.jam_title, host)))
        }
        return true
    }

    /** Looks for Jams and apps nearby while a screen that shows them is open (Connect, the Jam sheet). */
    fun look(on: Boolean) {
        local.update { it.copy(panelOpen = on) }
        main.post { nearby.look(on) }
    }

    private fun tell(event: JamGuest.Event) {
        if (event is JamGuest.Event.Nope && event.why == JamWire.Nope.MISSING) missingAt = android.os.SystemClock.uptimeMillis()
        fun hostName(who: String?) = who ?: context.getString(R.string.jam_the_host)
        fun title(who: String?) = context.getString(R.string.jam_title, hostName(who))
        val text = when (event) {
            is JamGuest.Event.CantReach -> context.getString(R.string.jam_cant_reach, event.who)
            is JamGuest.Event.Out -> when (event.why) {
                JamWire.Why.DECLINED -> context.getString(R.string.jam_out_declined, hostName(event.who))
                JamWire.Why.REMOVED -> context.getString(R.string.jam_out_removed, title(event.who))
                JamWire.Why.FULL -> context.getString(R.string.jam_out_full, title(event.who))
                JamWire.Why.VERSION -> context.getString(R.string.jam_out_version, hostName(event.who))
                JamWire.Why.NO_JAM -> context.getString(R.string.jam_out_nojam, hostName(event.who))
                null -> event.who?.let { context.getString(R.string.jam_out_lost, title(it)) }
                else -> context.getString(R.string.jam_out_ended, title(event.who))
            }
            is JamGuest.Event.Nope -> when (event.why) {
                JamWire.Nope.MISSING -> context.getString(
                    R.string.jam_nope_missing, hostName(event.who), event.title ?: context.getString(R.string.jam_nope_this_song)
                )
                JamWire.Nope.CONTROL -> context.getString(R.string.jam_nope_control, hostName(event.who))
                JamWire.Nope.SLOW -> context.getString(R.string.jam_nope_slow)
                else -> null
            }
        }
        text?.let(::toast)
    }

    private fun toast(text: String) {
        main.post { Toast.makeText(context, text, Toast.LENGTH_SHORT).show() }
    }

    // Searching the host's music as a guest

    /** Covers the host sent, by its song id. */
    val covers: StateFlow<Map<String, android.net.Uri>> get() = guest.covers

    /** Songs in the host's music for [q], or null when the host does not answer. */
    suspend fun searchHost(q: String): List<RemoteTrack>? {
        val answer = guest.search(q.trim().take(200)) ?: return null
        val songs = answer.optJSONArray("songs") ?: return emptyList()
        return List(songs.length()) { RemoteTrack.fromJson(songs.getJSONObject(it)) }
    }

    /** Adds one of the host's songs, found by searching its music. */
    fun addHostSong(id: String) {
        if (!guest.addById(id)) return
        toast(context.getString(R.string.jam_added, context.getString(R.string.jam_title, guest.state.value.host)))
    }

    private companion object {
        const val ADDED_WAIT_MS = 900L
        const val PREFS = "jam"
        const val KEY_NAME = "name"
    }

    // Debug only

    /** The port to listen on (`--es jamport`), so a test on the Mac can forward to it. */
    private var debugPort: Int? = null

    fun debugListenOn(port: Int) {
        debugPort = port
        host.listen(false)
        host.listen(true, port)
    }

    /** A Jam (with [jam]) or a device to invite at [address], as NSD does not cross the emulator's NAT. */
    fun debugAddNearby(address: String, who: String, jam: Boolean) {
        nearby.addManual(
            JamDevice("debug:$address", who, "$who's test", if (jam) "spotcopy-mac" else "spotcopy-android", if (jam) "debug" else null, address)
        )
    }

    /** Debug only: made-up people, to look at the screens on the emulator. [kind]: nearby, host, ask, invite or guest. */
    fun demo(kind: String) {
        val sam = JamPerson("g1", "Sam", "Sam's Pixel", "spotcopy-android")
        val lotte = JamPerson("g2", "Lotte", "Lotte's MacBook", "spotcopy-mac")
        val devices = listOf(
            JamDevice("d1", "Noor", "Noor's Galaxy", "pixelplayer"),
            JamDevice("d2", "Jesse", "Jesse's Pixel", "spotcopy-android")
        )
        // A real name reads better on the screenshots than the emulator's model name.
        val name = "Mark"
        val hostPerson = JamPerson(JamUiState.HOST_GID, name, "Mark's Pixel", JamWire.APP)
        val demo = when (kind) {
            "nearby" -> JamUiState(me = name, nearby = devices + JamDevice("j1", "Lotte", "Lotte's MacBook", "spotcopy-mac", jam = "x1"))
            "host" -> JamUiState(me = name, hosting = true, people = listOf(hostPerson, sam, lotte), nearby = devices, invited = setOf("d2"))
            "ask" -> JamUiState(me = name, hosting = true, people = listOf(hostPerson, lotte), nearby = devices, ask = JamAsk.Join(sam))
            "invite" -> JamUiState(me = name, ask = JamAsk.Invite(JamDevice("j1", "Lotte", "Lotte's MacBook", "spotcopy-mac", jam = "x1")))
            "guest" -> JamUiState(
                me = name, hostName = "Lotte", you = "g3",
                people = listOf(JamPerson(JamUiState.HOST_GID, "Lotte", "Lotte's MacBook", "spotcopy-mac"), sam, JamPerson("g3", name, "Mark's Pixel", JamWire.APP))
            )
            else -> null
        }
        local.update { it.copy(demo = demo) }
    }
}
