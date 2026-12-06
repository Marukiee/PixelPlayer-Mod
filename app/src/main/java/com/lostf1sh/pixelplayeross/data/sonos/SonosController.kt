package com.lostf1sh.pixelplayeross.data.sonos

import android.content.Context
import android.os.SystemClock
import android.widget.Toast
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import com.lostf1sh.pixelplayeross.R
import com.lostf1sh.pixelplayeross.data.preferences.UserPreferencesRepository
import com.lostf1sh.pixelplayeross.data.service.player.DualPlayerEngine
import com.lostf1sh.pixelplayeross.data.spotify.SpotifyIds
import com.lostf1sh.pixelplayeross.data.spotify.SpotifyItem
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import org.json.JSONArray
import org.json.JSONObject
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs
import kotlin.math.roundToInt

data class SonosSessionState(
    val group: SonosGroup,
    val isConnecting: Boolean = true,
    val isPlaying: Boolean = false,
    val groupVolume: Int? = null,
    val speakerVolumes: Map<String, Int> = emptyMap(),
    val isMuted: Boolean = false,
    /** Mod: the speaker plays its own music (Keep playing this); the phone only shows and controls it. */
    val speakerLed: Boolean = false
)

/**
 * Mod: a speaker the phone follows as it plays (Keep playing this, as in the companion app): what it plays, read every
 * second, and when that was read, so the position can go on between two readings.
 */
data class FollowedSpeaker(val group: SonosGroup, val now: SpeakerNow, val readAt: Long) {
    /** Where the song is now: the last reading plus the time since, while it plays; never past its end. */
    fun positionAt(time: Long): Long {
        val moved = if (now.state == SpeakerNow.State.Playing) (time - readAt).coerceAtLeast(0L) else 0L
        val at = now.positionMs + moved
        return if (now.durationMs > 0) at.coerceAtMost(now.durationMs) else at
    }

    /** The key of the song it plays: a new key is a new song. */
    val songKey: String get() = SPEAKER_SONG + listOf(now.title, now.artist, now.album).joinToString("|")
}

/** Mod: the id of a song a followed speaker plays: nothing to like, save or count. */
const val SPEAKER_SONG = "sonos:"

/**
 * Plays the app's queue on a Sonos group.
 *
 * The phone stays in charge: its player keeps running muted (see SonosAudioGate), so the
 * queue, notification, lock screen and swipes work as usual. Every user action on the phone
 * is sent to the speakers, which stream the songs from Navidrome. The Sonos leads on timing:
 * the muted phone is moved to the speaker's position and follows changes made in the Sonos app.
 * The Sonos queue holds the upcoming songs, so the music keeps going when the phone is off.
 */
/**
 * How far the speaker is ahead of the phone. The speaker only reports whole seconds, so one
 * reading says the true difference lies somewhere in a window of a second. Readings taken at
 * different moments within that second overlap in an ever smaller window, which gives the
 * difference to within a few hundred milliseconds after a handful of polls.
 */
internal class SpeakerOffsetEstimate {
    private var low = Long.MIN_VALUE
    private var high = Long.MAX_VALUE

    /** Takes one reading; returns the difference once it is known well enough, otherwise null. */
    fun add(speakerWholeSecondsMs: Long, phoneMs: Long): Long? {
        val sample = speakerWholeSecondsMs - phoneMs
        val newLow = maxOf(low, sample)
        val newHigh = minOf(high, sample + WINDOW_MS)
        // No overlap: one of the two clocks jumped, so what we had says nothing any more.
        if (newLow > newHigh) {
            low = sample
            high = sample + WINDOW_MS
        } else {
            low = newLow
            high = newHigh
        }
        return if (high - low <= MAX_WIDTH_MS) (low + high) / 2 else null
    }

    fun reset() {
        low = Long.MIN_VALUE
        high = Long.MAX_VALUE
    }

    private companion object {
        const val WINDOW_MS = 999L
        const val MAX_WIDTH_MS = 400L
    }
}

@Singleton
@OptIn(UnstableApi::class)
class SonosController @Inject constructor(
    @ApplicationContext private val context: Context,
    private val engine: DualPlayerEngine,
    private val resolver: SonosTrackResolver,
    userPreferencesRepository: UserPreferencesRepository,
    private val remotePlayer: dagger.Lazy<com.lostf1sh.pixelplayeross.data.remote.RemotePlayerController>
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val soap = SonosSoapClient()
    private val discovery = SonosDiscovery(context, soap)
    private val commandMutex = Mutex()
    private val prefs = context.getSharedPreferences("sonos", Context.MODE_PRIVATE)

    private val _groups = MutableStateFlow<List<SonosGroup>>(emptyList())
    val groups: StateFlow<List<SonosGroup>> = _groups.asStateFlow()

    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

    /** Whether the phone is on Wi-Fi (or Ethernet), the only way to the speakers. A VPN on top of it does not count. */
    private val _onHomeNetwork = MutableStateFlow(true)
    val onHomeNetwork: StateFlow<Boolean> = _onHomeNetwork.asStateFlow()

    private val _session = MutableStateFlow<SonosSessionState?>(null)
    val session: StateFlow<SonosSessionState?> = _session.asStateFlow()

    /** Favorite rooms and groups, each as the ids of its speakers; one id is a favorite room. Kept on the phone. */
    private val _favorites = MutableStateFlow(readFavorites())
    val favorites: StateFlow<List<Set<String>>> = _favorites.asStateFlow()

    private val volumeKeysEnabled = MutableStateFlow(true)

    private val _inAppVolumeKeys = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /**
     * A press of the volume keys while the app is open, for the volume bar above the mini player. Only the app's own
     * key handling sends it: keys outside the app and the Connect panel must not bring the bar up.
     */
    val inAppVolumeKeys: SharedFlow<Unit> = _inAppVolumeKeys.asSharedFlow()

    fun onInAppVolumeKey() {
        _inAppVolumeKeys.tryEmit(Unit)
    }

    /** The session, when the phone's volume keys should work on it. See [SonosSessionPlayer]. */
    val remoteVolume: StateFlow<SonosSessionState?> = _session
        .combine(volumeKeysEnabled) { state, keys -> state?.takeIf { keys && !it.isConnecting } }
        .stateIn(scope, SharingStarted.Eagerly, null)

    private var skipUnavailableSongs = true
    private var sonosEnabled = true
    private var lastRefreshAt = 0L
    private var active: ActiveSession? = null
    private var observedPlayer: Player? = null
    private var volumeJob: Job? = null
    private var pendingVolume: (suspend () -> Unit)? = null
    private var lastVolumeChangeAt = 0L
    /** Each room's volume at the start of the current group volume change. */
    private var volumeShares: Map<String, Int>? = null

    private class ActiveSession(var group: SonosGroup) {
        /** Mirror of the Sonos queue: track number = index + 1. */
        val queue = ArrayList<SonosTrack>()
        var transportState = ""
        var positionMs = 0L
        var lastTrackCommandAt = 0L
        var lastPlayPauseCommandAt = 0L
        var lastResetAt = 0L
        var lastLocalAutoTransitionAt = 0L
        /** We are moving the phone to follow the Sonos right now. The player reports that during the call. */
        var following = false
        /** Bumped by every sync request, so a sync that waited its turn can see a newer one behind it. */
        var syncGeneration = 0L
        var lastSkipAt = 0L
        /** The speaker went quiet during a run of skips and starts again on the song they end on. */
        var quietForSkips = false
        var skipStreak = 0
        /** The phone is skipping a song that is not on Navidrome; the Sonos must not restart. */
        var skipping = false
        /** The speaker could not seek while paused; put it on the phone's spot when it starts playing. */
        var alignOnPlay = false
        var pendingJump = false
        /** Picked up again after the app was closed: the phone follows the speaker until it has caught up. */
        var resumedUntil = 0L
        val speakerOffset = SpeakerOffsetEstimate()
        /** The speaker's last time in the song, and when it last moved: a speaker that says it plays but stands still has a problem. */
        var lastSpeakerMs = -1L
        var speakerMovedAt = 0L
        var stallHandled = false
        var pollJob: Job? = null
        var syncJob: Job? = null
        var appendJob: Job? = null
        /** Mod: Keep playing this. The speaker plays its own music: nothing of the phone is ever sent to it. */
        var speakerLed = false
        /** Mod: until when a reading may not undo what the user just did (the speaker takes a moment). */
        var quietUntil = 0L
        /** Mod: until when a reading of the followed queue may not undo a move or removal the user just made. */
        var queueQuietUntil = 0L
    }

    private data class LocalState(
        val upcomingIds: List<String>,
        val currentMediaId: String,
        val positionMs: Long,
        val playWhenReady: Boolean,
        val isPlaying: Boolean,
        /** Each Spotify song or episode among [upcomingIds]. */
        val spotifyTracks: Map<String, SpotifyItem>
    )

    init {
        watchHomeNetwork()
        // Rooms from the last search show up right away; a fresh search runs in the background.
        _groups.value = discovery.cachedGroups()
        scope.launch { resumeSavedSession() }
        scope.launch {
            userPreferencesRepository.sonosSkipUnavailableFlow.collect { skipUnavailableSongs = it }
        }
        scope.launch {
            userPreferencesRepository.sonosVolumeKeysFlow.collect { volumeKeysEnabled.value = it }
        }
        scope.launch {
            userPreferencesRepository.sonosEnabledFlow.collect { enabled ->
                sonosEnabled = enabled
                if (enabled) warmUp()
            }
        }
        engine.addPlayerSwapListener { newPlayer ->
            if (active?.speakerLed == false) attachTo(newPlayer)
            if (active?.speakerLed == true) {
                // A crossfade can hand over to the other player while following: it waits too.
                ownQuietSince = now()
                newPlayer.pause()
                listenOwnWhileFollowing(newPlayer)
            }
        }
    }

    // ─── Discovery and groups ─────────────────────────────────────────────

    /** Searches in the background when the last search is older than a minute, so Connect opens with rooms. */
    fun warmUp() {
        if (!sonosEnabled || now() - lastRefreshAt < WARM_UP_INTERVAL_MS) return
        refresh()
    }

    private var groupWatch: Job? = null

    /**
     * While the connect panel is open, reads the groups every few seconds from a speaker we know, so grouping in the
     * Sonos app shows right away. One small request each time, no search of the network.
     */
    fun watchGroups(on: Boolean) {
        groupWatch?.cancel()
        groupWatch = null
        if (!on || !sonosEnabled) return
        groupWatch = scope.launch {
            readOthers()
            while (isActive) {
                delay(GROUP_WATCH_MS)
                readOthers()
                // During a session the poll already reads them.
                if (active != null) continue
                val host = _groups.value.firstOrNull()?.coordinator?.host ?: continue
                runCatching { withContext(Dispatchers.Default) { discovery.readGroups(host) } }
                    .onSuccess { if (it.isNotEmpty()) applyGroups(it) }
            }
        }
    }

    fun refresh() {
        if (_isScanning.value) return
        lastRefreshAt = now()
        scope.launch {
            _isScanning.value = true
            try {
                val found = discovery.discoverGroups()
                // An empty answer on a flaky network should not wipe the rooms we know.
                if (found.isNotEmpty() || _groups.value.isEmpty()) applyGroups(found)
            } finally {
                _isScanning.value = false
            }
        }
    }

    private fun applyGroups(groups: List<SonosGroup>) {
        // Read every few seconds now: only write them away when something changed.
        val changed = groups != _groups.value
        _groups.value = groups
        if (changed && groups.isNotEmpty()) discovery.saveGroups(groups)
        val s = active ?: return
        val updated = groups.firstOrNull { it.coordinatorUuid == s.group.coordinatorUuid }
        if (updated != null) {
            s.group = updated
            _session.update { it?.copy(group = updated) }
        } else if (groups.isNotEmpty()) {
            // Our speaker joined another group in the Sonos app.
            endSession(R.string.sonos_msg_taken_over, s.group.coordinator.name, pauseLocal = true)
        }
    }

    /** Puts exactly [memberUuids] (plus the coordinator) in the group, like the Sonos app's Group screen. */
    fun setGroupMembers(groupId: String, memberUuids: Set<String>) {
        val group = _groups.value.firstOrNull { it.id == groupId } ?: return
        val everyone = _groups.value.flatMap { it.members }
        val coordinator = group.coordinator
        scope.launch {
            commandMutex.withLock {
                runCatching {
                    for (speaker in everyone) {
                        if (speaker.uuid == coordinator.uuid) continue
                        val inGroup = group.members.any { it.uuid == speaker.uuid }
                        val wanted = speaker.uuid in memberUuids
                        if (wanted && !inGroup) {
                            soap.call(
                                speaker.host, SonosService.AV_TRANSPORT, "SetAVTransportURI",
                                "InstanceID" to 0,
                                "CurrentURI" to "x-rincon:${coordinator.uuid}",
                                "CurrentURIMetaData" to ""
                            )
                        } else if (!wanted && inGroup) {
                            soap.call(
                                speaker.host, SonosService.AV_TRANSPORT, "BecomeCoordinatorOfStandaloneGroup",
                                "InstanceID" to 0
                            )
                        }
                    }
                }.onFailure(::report)
            }
            delay(700)
            runCatching { discovery.readGroups(coordinator.host) }.onSuccess(::applyGroups)
            active?.let { refreshVolumes(it) }
        }
    }

    /** Every room of the group plays on its own again. */
    fun ungroup(groupId: String) = setGroupMembers(groupId, emptySet())

    fun toggleFavorite(memberUuids: Set<String>) {
        if (memberUuids.isEmpty()) return
        val current = _favorites.value
        val next = if (memberUuids in current) current - setOf(memberUuids) else current + listOf(memberUuids)
        _favorites.value = next
        prefs.edit().putString(KEY_FAVORITES, JSONArray(next.map { JSONArray(it.toList()) }).toString()).apply()
    }

    private fun readFavorites(): List<Set<String>> = runCatching {
        val array = JSONArray(prefs.getString(KEY_FAVORITES, null) ?: return emptyList())
        (0 until array.length()).mapNotNull { index ->
            array.optJSONArray(index)?.let { ids -> (0 until ids.length()).map { ids.getString(it) }.toSet() }
                ?.takeIf { it.isNotEmpty() }
        }
    }.getOrDefault(emptyList())

    /**
     * Plays on a favorite: a favorite that is a group right now just plays there; otherwise its rooms are grouped
     * first, around a room of it that already leads a group, so the fewest speakers change.
     */
    fun playFavorite(memberUuids: Set<String>) {
        if (!explainIfNoHomeNetwork()) return
        val groups = _groups.value
        groups.firstOrNull { group -> group.members.map { it.uuid }.toSet() == memberUuids }?.let {
            connect(it.id)
            return
        }
        val everyone = groups.flatMap { it.members }.associateBy { it.uuid }
        val wanted = memberUuids.filter { it in everyone }
        if (wanted.isEmpty()) {
            toast(context.getString(R.string.sonos_favorite_gone))
            return
        }
        val coordinatorUuid = wanted.firstOrNull { uuid -> groups.any { it.coordinatorUuid == uuid } } ?: wanted.first()
        val coordinator = everyone.getValue(coordinatorUuid)
        val ownGroup = groups.firstOrNull { it.coordinatorUuid == coordinatorUuid }
        scope.launch {
            commandMutex.withLock {
                runCatching {
                    // In someone else's group now: on its own first, so it can lead.
                    if (ownGroup == null) {
                        soap.call(coordinator.host, SonosService.AV_TRANSPORT, "BecomeCoordinatorOfStandaloneGroup", "InstanceID" to 0)
                    }
                    // Rooms of its group that are not in the favorite go on their own.
                    ownGroup?.members?.filter { it.uuid != coordinatorUuid && it.uuid !in memberUuids }?.forEach { speaker ->
                        soap.call(speaker.host, SonosService.AV_TRANSPORT, "BecomeCoordinatorOfStandaloneGroup", "InstanceID" to 0)
                    }
                    for (uuid in wanted) {
                        if (uuid == coordinatorUuid || ownGroup?.members?.any { it.uuid == uuid } == true) continue
                        soap.call(
                            everyone.getValue(uuid).host, SonosService.AV_TRANSPORT, "SetAVTransportURI",
                            "InstanceID" to 0,
                            "CurrentURI" to "x-rincon:$coordinatorUuid",
                            "CurrentURIMetaData" to ""
                        )
                    }
                }.onFailure(::report)
            }
            delay(700)
            val fresh = runCatching { discovery.readGroups(coordinator.host) }.getOrNull() ?: return@launch
            applyGroups(fresh)
            fresh.firstOrNull { it.coordinatorUuid == coordinatorUuid }?.let { connect(it.id) }
        }
    }

    /** Adds the rooms of [groupId] to the group that is playing now. */
    fun addToActiveGroup(groupId: String) {
        val s = active ?: return
        val playing = _groups.value.firstOrNull { it.coordinatorUuid == s.group.coordinatorUuid } ?: return
        val extra = _groups.value.firstOrNull { it.id == groupId } ?: return
        setGroupMembers(playing.id, (playing.members + extra.members).map { it.uuid }.toSet())
    }

    // ─── Session ──────────────────────────────────────────────────────────

    private fun saveSession(s: ActiveSession) {
        prefs.edit().putString(
            KEY_SESSION,
            JSONObject()
                .put("coordinator", s.group.coordinatorUuid)
                .put("at", System.currentTimeMillis())
                .put("queue", JSONArray(s.queue.map { it.mediaId }))
                .toString()
        ).apply()
    }

    private fun clearSavedSession() {
        prefs.edit().remove(KEY_SESSION).apply()
    }

    /**
     * The app was closed or killed while the speakers kept going: picks the session up again,
     * and the phone follows the speaker from there. Starts by muting, because the queue the
     * app restores may start playing before the speakers have answered.
     */
    private suspend fun resumeSavedSession() {
        val saved = prefs.getString(KEY_SESSION, null)
            ?.let { runCatching { JSONObject(it) }.getOrNull() } ?: return
        engine.setRemoteOutputActive(true)
        val group = _groups.value.firstOrNull { it.coordinatorUuid == saved.optString("coordinator") }
        val nrTracks = group?.let { speakerQueueLength(it, saved.optLong("at")) }
        if (group == null || nrTracks == null || resolver.prepare() != null) {
            clearSavedSession()
            if (active == null) engine.setRemoteOutputActive(false)
            return
        }
        val ids = saved.optJSONArray("queue")?.let { array -> List(array.length()) { array.optString(it) } }.orEmpty()
        val resolved = resolver.resolve(ids, spotifyTracksInPlayer())
        // Something else was connected to in the meantime.
        if (active != null) return
        val s = ActiveSession(group)
        s.queue += ids.mapNotNull { resolved[it] }.take(nrTracks)
        s.lastResetAt = 1L
        s.resumedUntil = now() + RESUME_GRACE_MS
        active = s
        _session.value = SonosSessionState(group, isConnecting = false)
        attachTo(engine.masterPlayer)
        refreshVolumes(s)
        startPolling(s)
    }

    /** How many songs are on the speaker's queue, or null when the speaker is not ours any more. */
    private suspend fun speakerQueueLength(group: SonosGroup, savedAt: Long): Int? = runCatching {
        val host = group.coordinator.host
        val media = soap.callQuick(host, SonosService.AV_TRANSPORT, "GetMediaInfo", "InstanceID" to 0)
        if (media["CurrentURI"] != group.queueUri) return null
        val state = soap.callQuick(host, SonosService.AV_TRANSPORT, "GetTransportInfo", "InstanceID" to 0)["CurrentTransportState"]
        val recent = System.currentTimeMillis() - savedAt < RESUME_PAUSED_WITHIN_MS
        val goesOn = state == "PLAYING" || state == "TRANSITIONING" || (state == "PAUSED_PLAYBACK" && recent)
        if (goesOn) media["NrTracks"]?.toIntOrNull() else null
    }.getOrNull()

    fun connect(groupId: String) {
        val group = _groups.value.firstOrNull { it.id == groupId } ?: return
        if (!explainIfNoHomeNetwork()) return
        val previous = active
        if (previous?.group?.coordinatorUuid == group.coordinatorUuid && !previous.speakerLed) return
        // Mod: from a followed speaker the phone's own music goes there, paused as it waited; the speaker is not paused.
        if (previous?.speakerLed == true) stopFollowingState()
        scope.launch {
            if (previous != null) {
                stopJobs(previous)
                active = null
                if (!previous.speakerLed) commandMutex.withLock { runCatching { avt(previous, "Pause") } }
            }
            _session.value = SonosSessionState(group)
            val problem = resolver.prepare()
            if (problem != null) {
                _session.value = null
                if (previous != null) restorePhone(pauseLocal = true)
                toast(problemMessage(problem))
                return@launch
            }
            val s = ActiveSession(group)
            active = s
            engine.setRemoteOutputActive(true)
            // One place plays at a time: a phone playing as remote player pauses.
            remotePlayer.get().switchToPhone()
            attachTo(engine.masterPlayer)
            val ok = withContext(NonCancellable) {
                commandMutex.withLock {
                    runCatching {
                        avt(s, "SetPlayMode", "NewPlayMode" to "NORMAL")
                        syncNow(s, jump = true, forceReset = true)
                    }.onFailure { report(it) }.isSuccess
                }
            }
            if (!ok) {
                endSession(null, null, pauseLocal = false)
                return@launch
            }
            _session.update { it?.copy(isConnecting = false) }
            refreshVolumes(s)
            startPolling(s)
        }
    }

    /** Back to the phone: the Sonos pauses and the phone plays on from the same spot. */
    fun switchToPhone() {
        val s = active ?: return
        if (s.speakerLed) { letGo(); return }
        scope.launch {
            stopJobs(s)
            commandMutex.withLock { runCatching { avt(s, "Pause") } }
            endSession(null, null, pauseLocal = false)
        }
    }

    private fun endSession(messageRes: Int?, arg: String?, pauseLocal: Boolean) {
        val s = active ?: return
        if (s.speakerLed) { letGo(); return }
        stopJobs(s)
        active = null
        clearSavedSession()
        detach()
        restorePhone(pauseLocal)
        resolver.clearSession()
        _session.value = null
        if (messageRes != null) toast(context.getString(messageRes, arg ?: ""))
    }

    private fun restorePhone(pauseLocal: Boolean) {
        if (pauseLocal) {
            engine.masterPlayer.pause()
            dropSpotifySongs()
            // Let the pause reach the audio sink before the sound comes back.
            scope.launch {
                delay(300)
                if (active == null) engine.setRemoteOutputActive(false)
            }
        } else {
            dropSpotifySongs()
            engine.setRemoteOutputActive(false)
        }
    }

    private fun stopJobs(s: ActiveSession) {
        s.pollJob?.cancel()
        s.syncJob?.cancel()
        s.appendJob?.cancel()
    }

    // ─── What other speakers play, and following one (Mod) ────────────────

    private val _others = MutableStateFlow<Map<String, SpeakerNow>>(emptyMap())

    /**
     * What each group plays that is not this phone's music, by the lead's uuid: another app, the Sonos app, Spotify,
     * the radio or the TV. Read every few seconds while Connect is open. The position is left at 0, so a row only
     * changes when the song or the state does.
     */
    val others: StateFlow<Map<String, SpeakerNow>> = _others.asStateFlow()

    private val _followed = MutableStateFlow<FollowedSpeaker?>(null)

    /** The speaker the phone follows as it plays (Keep playing this), or null. */
    val followed: StateFlow<FollowedSpeaker?> = _followed.asStateFlow()

    /** Read by the media session's player on every call: while true, the phone only shows and controls the speaker. */
    val isFollowingSpeaker: Boolean get() = _followed.value != null

    private val _followedQueue = MutableStateFlow<SpeakerQueue?>(null)

    /**
     * The followed speaker's own queue and where it is in it, while it plays its queue (Mark, 2026-12-06: following a
     * speaker that another app filled, the queue stayed empty). The other app put its upcoming songs there, so the player
     * shows them as the queue; null when the speaker plays something else (the radio, Spotify, a single stream).
     */
    val followedQueue: StateFlow<SpeakerQueue?> = _followedQueue.asStateFlow()

    /** When each group was last seen playing, by the lead's uuid, for [pausedBriefly]. */
    private val lastPlayingAt = HashMap<String, Long>()

    private val _pausedBriefly = MutableStateFlow<Set<String>>(emptySet())

    /**
     * Groups in [others] that are paused but played less than [PAUSE_GRACE_MS] ago: Connect keeps their song (Mark,
     * 2026-12-06: a short pause should not make the song go). A speaker already paused when Connect opens has no line.
     */
    val pausedBriefly: StateFlow<Set<String>> = _pausedBriefly.asStateFlow()

    private suspend fun readOthers() {
        val skip = active?.takeIf { !it.speakerLed }?.group?.coordinatorUuid
        val groups = _groups.value.filter { it.coordinatorUuid != skip }
        if (groups.isEmpty()) { _pausedBriefly.value = emptySet(); _others.value = emptyMap(); return }
        val read = withContext(Dispatchers.IO) {
            coroutineScope { groups.map { g -> async { g.coordinatorUuid to readNow(g.coordinator.host) } }.awaitAll() }
        }
        val found = read.mapNotNull { (uuid, now) -> now?.takeIf { it.hasContent }?.let { uuid to it.copy(positionMs = 0) } }.toMap()
        val at = now()
        found.forEach { (uuid, now) -> if (now.state == SpeakerNow.State.Playing) lastPlayingAt[uuid] = at }
        _pausedBriefly.value = found.filter { (uuid, now) ->
            now.state == SpeakerNow.State.Paused && lastPlayingAt[uuid]?.let { at - it < PAUSE_GRACE_MS } == true
        }.keys
        _others.value = found
    }

    /** Only reads: GetTransportInfo, GetPositionInfo and GetMediaInfo on a group's lead. Null when it does not answer. */
    private suspend fun readNow(host: String): SpeakerNow? = runCatching {
        val transport = soap.callQuick(host, SonosService.AV_TRANSPORT, "GetTransportInfo", "InstanceID" to 0)
        val position = soap.callQuick(host, SonosService.AV_TRANSPORT, "GetPositionInfo", "InstanceID" to 0)
        val media = runCatching { soap.callQuick(host, SonosService.AV_TRANSPORT, "GetMediaInfo", "InstanceID" to 0) }
            .getOrDefault(emptyMap())
        SpeakerNow.parse(transport, position, media, host)
    }.getOrNull()

    /**
     * Keep playing this: the phone takes the speaker over as it plays. Its own song and queue wait, paused; the player,
     * the notification and the lock screen show the speaker's song, and their buttons and the volume work the speaker.
     * Nothing of the phone is sent to the speaker, so its own queue (or Spotify, or the radio) plays on.
     */
    fun follow(groupId: String) {
        val group = _groups.value.firstOrNull { it.id == groupId } ?: return
        if (!explainIfNoHomeNetwork()) return
        val previous = active
        if (previous?.speakerLed == true && previous.group.coordinatorUuid == group.coordinatorUuid) return
        scope.launch {
            if (previous != null) {
                stopJobs(previous)
                active = null
                if (!previous.speakerLed) {
                    // The phone's music stops where it played; the speaker it was on pauses.
                    commandMutex.withLock { runCatching { avt(previous, "Pause") } }
                    detach()
                    clearSavedSession()
                    resolver.clearSession()
                }
            }
            remotePlayer.get().switchToPhone()
            engine.masterPlayer.pause()
            engine.setRemoteOutputActive(true)
            ownQuietSince = now()
            listenOwnWhileFollowing(engine.masterPlayer)
            val s = ActiveSession(group).apply { speakerLed = true }
            active = s
            val first = readNow(group.coordinator.host) ?: _others.value[group.coordinatorUuid]
                ?: SpeakerNow(SpeakerNow.State.Stopped, SpeakerNow.Source.Other, "")
            _followed.value = FollowedSpeaker(group, first, now())
            _session.value = SonosSessionState(
                group, isConnecting = false, isPlaying = first.state == SpeakerNow.State.Playing, speakerLed = true
            )
            onFollowChanged?.invoke()
            refreshVolumes(s)
            refreshFollowedQueue(s, first)
            startFollowPolling(s)
        }
    }

    /**
     * Reads the followed speaker's own queue when it plays from it: only reads (a Browse of "Q:0"). Nothing to read when it
     * plays something else; a speaker that does not answer keeps the queue it showed.
     */
    private suspend fun refreshFollowedQueue(s: ActiveSession, read: SpeakerNow, force: Boolean = false) {
        if (read.source != SpeakerNow.Source.Queue) { _followedQueue.value = null; return }
        if (!force && now() < s.queueQuietUntil) return
        val items = readSpeakerQueue(s.group.coordinator.host) ?: return
        if (active !== s || (!force && now() < s.queueQuietUntil)) return
        val index = (read.trackNumber - 1).takeIf { it in items.indices }
        _followedQueue.value = if (items.isEmpty() || index == null) null else SpeakerQueue(items, index)
    }

    /** A speaker's own queue (a Browse of "Q:0", page by page), or null when it does not answer. Only reads. */
    private suspend fun readSpeakerQueue(host: String): List<SpeakerQueueItem>? {
        val items = ArrayList<SpeakerQueueItem>()
        return runCatching {
            while (items.size < FOLLOW_QUEUE_LIMIT) {
                val out = soap.callQuick(
                    host, SonosService.CONTENT_DIRECTORY, "Browse",
                    "ObjectID" to "Q:0", "BrowseFlag" to "BrowseDirectChildren",
                    "Filter" to "dc:title,res,dc:creator,upnp:album,upnp:albumArtURI",
                    "StartingIndex" to items.size, "RequestedCount" to 100, "SortCriteria" to ""
                )
                val page = SpeakerNow.queueItems(out["Result"].orEmpty(), host)
                items += page
                val total = out["TotalMatches"]?.toIntOrNull() ?: items.size
                if (page.isEmpty() || items.size >= total) break
            }
            items
        }.getOrNull()
    }

    /**
     * Mod: a song of the followed speaker's queue moved (dragged in the queue): the speaker's queue moves it too
     * (ReorderTracksInQueue), and the app that filled it takes the new order over (Mark, 2026-12-06). The queue shows the
     * move at once. Only songs after the one that plays move; the playing one stays where it is.
     */
    fun followMove(from: Int, to: Int) {
        val s = active?.takeIf { it.speakerLed } ?: return
        val queue = _followedQueue.value ?: return
        if (from == to || from !in queue.items.indices || to !in queue.items.indices) return
        if (from <= queue.index || to <= queue.index) return
        _followedQueue.value = SpeakerQueue(queue.items.toMutableList().apply { add(to, removeAt(from)) }, queue.index)
        // Before which song (by its number before the move) it goes: past its own place counts one further.
        val insertBefore = if (to > from) to + 2 else to + 1
        editFollowedQueue(s) {
            avt(s, "ReorderTracksInQueue", "StartingIndex" to from + 1, "NumberOfTracks" to 1, "InsertBefore" to insertBefore, "UpdateID" to 0)
        }
    }

    /** Mod: a song taken out of the followed speaker's queue (swiped away). Never the one that plays. */
    fun followRemove(index: Int) {
        val s = active?.takeIf { it.speakerLed } ?: return
        val queue = _followedQueue.value ?: return
        if (index !in queue.items.indices || index <= queue.index) return
        _followedQueue.value = SpeakerQueue(queue.items.toMutableList().apply { removeAt(index) }, queue.index)
        editFollowedQueue(s) { avt(s, "RemoveTrackFromQueue", "ObjectID" to "Q:0/${index + 1}", "UpdateID" to 0) }
    }

    /** Mod: a song of the followed speaker's queue to right after the one that plays. */
    fun followPlayNext(index: Int) {
        val queue = _followedQueue.value ?: return
        if (index > queue.index + 1) followMove(index, queue.index + 1)
    }

    /** Mod: everything after the playing song out of the followed speaker's queue. */
    fun followClearUpcoming() {
        val s = active?.takeIf { it.speakerLed } ?: return
        val queue = _followedQueue.value ?: return
        val after = queue.items.size - queue.index - 1
        if (after <= 0) return
        _followedQueue.value = SpeakerQueue(queue.items.take(queue.index + 1), queue.index)
        editFollowedQueue(s) {
            avt(s, "RemoveTrackRangeFromQueue", "UpdateID" to 0, "StartingIndex" to queue.index + 2, "NumberOfTracks" to after)
        }
    }

    /** Sends a change of the followed queue, then reads the queue again; a reading in between can't undo it. */
    private fun editFollowedQueue(s: ActiveSession, edit: suspend () -> Unit) {
        s.queueQuietUntil = now() + FOLLOW_QUEUE_EDIT_QUIET_MS
        val name = s.group.coordinator.name
        command(s) {
            runCatching { edit() }.onFailure { toast(context.getString(R.string.sonos_follow_cannot_change_queue, name)) }
            readNow(s.group.coordinator.host)?.let { refreshFollowedQueue(s, it, force = true) }
            s.queueQuietUntil = 0L
        }
    }

    /** A song in the followed speaker's queue was tapped: the speaker plays it (Seek to its number, then Play). */
    fun followJumpTo(index: Int) {
        val s = active?.takeIf { it.speakerLed } ?: return
        val queue = _followedQueue.value ?: return
        if (index !in queue.items.indices || index == queue.index) return
        s.quietUntil = now() + FOLLOW_SKIP_QUIET_MS
        val name = s.group.coordinator.name
        command(s) {
            runCatching {
                avt(s, "Seek", "Unit" to "TRACK_NR", "Target" to index + 1)
                avt(s, "Play", "Speed" to 1)
            }.onFailure { toast(context.getString(R.string.sonos_follow_cannot_skip, name)) }
        }
    }

    /** Called when following starts, ends or the followed song changes, so the media session can tell Android. */
    var onFollowChanged: (() -> Unit)? = null

    private fun startFollowPolling(s: ActiveSession) {
        s.pollJob?.cancel()
        s.pollJob = scope.launch {
            var tick = 0
            var failures = 0
            var queueReadAt: Pair<Int, SpeakerNow.Source>? = null
            while (isActive && active === s) {
                delay(FOLLOW_POLL_MS)
                tick++
                val read = readNow(s.group.coordinator.host)
                if (read == null) {
                    if (++failures >= MAX_POLL_FAILURES) { letGo(); return@launch }
                    continue
                }
                failures = 0
                showReading(s, read)
                // The queue again when the speaker moved to another song, and every few seconds, as the app that filled it
                // adds the rest of its songs in the background.
                val at = read.trackNumber to read.source
                if (at != queueReadAt || tick % FOLLOW_QUEUE_TICKS == 0) {
                    queueReadAt = at
                    refreshFollowedQueue(s, read)
                }
                if (tick % GROUP_POLL_TICKS == 0) {
                    refreshVolumes(s)
                    runCatching { withContext(Dispatchers.Default) { discovery.readGroups(s.group.coordinator.host) } }
                        .onSuccess { if (it.isNotEmpty()) applyGroups(it) }
                }
            }
        }
    }

    private fun showReading(s: ActiveSession, read: SpeakerNow) {
        val current = _followed.value ?: return
        if (active !== s) return
        val newSong = FollowedSpeaker(s.group, read, 0).songKey != current.songKey
        val quiet = now() < s.quietUntil
        val next = when {
            newSong -> FollowedSpeaker(s.group, read, now())
            // Right after a tap the speaker may still say the old state: keep what the user chose.
            quiet -> current
            else -> {
                val drift = kotlin.math.abs(current.positionAt(now()) - read.positionMs)
                if (read.state != current.now.state || drift > FOLLOW_DRIFT_MS) FollowedSpeaker(s.group, read, now()) else current
            }
        }
        if (next !== current) {
            _followed.value = next
            _session.update { it?.copy(isPlaying = next.now.state == SpeakerNow.State.Playing, group = s.group) }
            onFollowChanged?.invoke()
        }
    }

    /** Play or pause on the followed speaker. The button shows it at once. */
    fun followSetPlaying(play: Boolean) {
        val s = active?.takeIf { it.speakerLed } ?: return
        val current = _followed.value ?: return
        val state = if (play) SpeakerNow.State.Playing else SpeakerNow.State.Paused
        val at = now()
        _followed.value = FollowedSpeaker(s.group, current.now.copy(state = state, positionMs = current.positionAt(at)), at)
        _session.update { it?.copy(isPlaying = play) }
        s.quietUntil = at + FOLLOW_TAP_QUIET_MS
        onFollowChanged?.invoke()
        command(s) { if (play) avt(s, "Play", "Speed" to 1) else avt(s, "Pause") }
    }

    fun followSeek(positionMs: Long) {
        val s = active?.takeIf { it.speakerLed } ?: return
        val current = _followed.value ?: return
        val target = positionMs.coerceAtLeast(0L).let { if (current.now.durationMs > 0) it.coerceAtMost(current.now.durationMs) else it }
        val at = now()
        _followed.value = FollowedSpeaker(s.group, current.now.copy(positionMs = target), at)
        s.quietUntil = at + FOLLOW_SKIP_QUIET_MS
        onFollowChanged?.invoke()
        command(s) { avt(s, "Seek", "Unit" to "REL_TIME", "Target" to SonosSoapClient.msToHms(target)) }
    }

    /** Next or previous on the speaker's own queue. Previous starts the song again when it is past 3 s, as usual. */
    fun followSkip(next: Boolean) {
        val s = active?.takeIf { it.speakerLed } ?: return
        val current = _followed.value ?: return
        if (!next && current.positionAt(now()) > 3_000) { followSeek(0); return }
        s.quietUntil = now() + FOLLOW_SKIP_QUIET_MS
        val name = s.group.coordinator.name
        command(s) {
            runCatching { avt(s, if (next) "Next" else "Previous") }
                .onFailure { toast(context.getString(R.string.sonos_follow_cannot_skip, name)) }
        }
    }

    /** The phone lets go of the followed speaker, which plays on; the phone's own song is back, paused. */
    fun letGo() {
        val s = active?.takeIf { it.speakerLed } ?: return
        stopJobs(s)
        active = null
        stopFollowingState()
        restorePhone(pauseLocal = true)
    }

    /**
     * The phone's own player starting while following means the user started music of their own (a list, a song, the
     * queue): it plays on the followed speaker. The play button itself works the speaker, so it never gets here.
     */
    private val ownWhileFollowing = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (!isPlaying || active?.speakerLed != true) return
            // Right after following began or the players swapped it is the phone's own music finishing a fade or a
            // crossfade, not a choice: it waits.
            if (now() - ownQuietSince < OWN_QUIET_MS) { ownListenedPlayer?.pause(); return }
            playOwnMusicOnFollowed()
        }
    }
    private var ownListenedPlayer: Player? = null
    private var ownQuietSince = 0L

    private fun listenOwnWhileFollowing(player: Player?) {
        ownListenedPlayer?.removeListener(ownWhileFollowing)
        ownListenedPlayer = player
        player?.addListener(ownWhileFollowing)
    }

    private fun stopFollowingState() {
        listenOwnWhileFollowing(null)
        _followedQueue.value = null
        if (_followed.value == null) return
        _followed.value = null
        _session.value = null
        onFollowChanged?.invoke()
    }

    /**
     * The user picked a song of their own while following: it plays on the followed speaker, as when connecting to it.
     * The phone stops following at once, so the play that comes right after this works the phone's own player.
     */
    fun playOwnMusicOnFollowed() {
        val group = active?.takeIf { it.speakerLed }?.group ?: return
        connect(group.id)
    }

    // ─── Volume ───────────────────────────────────────────────────────────

    /**
     * Sets the group volume like the Sonos app: every room keeps its share, so a loud room
     * moves faster than a quiet one. The shares are taken at the start of a drag or a run of
     * key presses, so going down and back up again ends where it started.
     */
    fun setGroupVolume(volume: Int) {
        val s = active ?: return
        val state = _session.value ?: return
        val v = volume.coerceIn(0, 100)
        if (state.isMuted) setGroupMuted(false)
        val members = s.group.members
        if (members.size < 2 || members.any { it.uuid !in state.speakerVolumes }) {
            _session.update { it?.copy(groupVolume = v) }
            sendVolume {
                soap.call(
                    s.group.coordinator.host, SonosService.GROUP_RENDERING_CONTROL, "SetGroupVolume",
                    "InstanceID" to 0, "DesiredVolume" to v
                )
            }
            return
        }
        val base = volumeShares?.takeIf {
            now() - lastVolumeChangeAt < VOLUME_GESTURE_MS && it.keys == members.map { m -> m.uuid }.toSet()
        } ?: members.associate { it.uuid to state.speakerVolumes.getValue(it.uuid) }
        volumeShares = base
        val targets = groupVolumeTargets(base, v)
        _session.update { it?.copy(groupVolume = v, speakerVolumes = it.speakerVolumes + targets) }
        sendVolume {
            coroutineScope {
                members.map { speaker ->
                    async {
                        soap.call(
                            speaker.host, SonosService.RENDERING_CONTROL, "SetVolume",
                            "InstanceID" to 0, "Channel" to "Master", "DesiredVolume" to targets.getValue(speaker.uuid)
                        )
                    }
                }.awaitAll()
            }
        }
    }

    fun setGroupMuted(muted: Boolean) {
        val s = active ?: return
        lastVolumeChangeAt = now()
        _session.update { it?.copy(isMuted = muted) }
        scope.launch {
            runCatching {
                soap.call(
                    s.group.coordinator.host, SonosService.GROUP_RENDERING_CONTROL, "SetGroupMute",
                    "InstanceID" to 0, "DesiredMute" to if (muted) 1 else 0
                )
            }.onFailure(::report)
        }
    }

    fun setSpeakerVolume(uuid: String, volume: Int) {
        val s = active ?: return
        val speaker = s.group.members.firstOrNull { it.uuid == uuid } ?: return
        val v = volume.coerceIn(0, 100)
        // A room set by hand gets a new share for the next group change.
        volumeShares = null
        _session.update { state ->
            val speakers = state?.speakerVolumes.orEmpty() + (uuid to v)
            state?.copy(speakerVolumes = speakers, groupVolume = speakers.values.average().roundToInt())
        }
        sendVolume {
            soap.call(
                speaker.host, SonosService.RENDERING_CONTROL, "SetVolume",
                "InstanceID" to 0, "Channel" to "Master", "DesiredVolume" to v
            )
        }
    }

    /** For the phone's volume keys. Returns false when no Sonos session is active. */
    fun adjustGroupVolume(delta: Int): Boolean {
        val state = _session.value ?: return false
        if (state.isConnecting) return true
        setGroupVolume((state.groupVolume ?: 20) + delta)
        return true
    }

    /**
     * Sends only the newest volume, one at a time: a call that is already on its way cannot be
     * taken back, so sending the next one alongside it could let the older value win.
     */
    private fun sendVolume(block: suspend () -> Unit) {
        lastVolumeChangeAt = SystemClock.elapsedRealtime()
        pendingVolume = block
        if (volumeJob?.isActive == true) return
        volumeJob = scope.launch {
            delay(90)
            while (true) {
                val next = pendingVolume ?: break
                pendingVolume = null
                runCatching { next() }.onFailure(::report)
            }
        }
    }

    private suspend fun refreshVolumes(s: ActiveSession) {
        if (SystemClock.elapsedRealtime() - lastVolumeChangeAt < 2_000) return
        runCatching {
            val group = soap.call(
                s.group.coordinator.host, SonosService.GROUP_RENDERING_CONTROL, "GetGroupVolume",
                "InstanceID" to 0
            )["CurrentVolume"]?.toIntOrNull()
            val muted = runCatching {
                soap.call(
                    s.group.coordinator.host, SonosService.GROUP_RENDERING_CONTROL, "GetGroupMute",
                    "InstanceID" to 0
                )["CurrentMute"] == "1"
            }.getOrDefault(false)
            val speakers = if (s.group.members.size > 1) {
                s.group.members.associate { speaker ->
                    speaker.uuid to (soap.call(
                        speaker.host, SonosService.RENDERING_CONTROL, "GetVolume",
                        "InstanceID" to 0, "Channel" to "Master"
                    )["CurrentVolume"]?.toIntOrNull() ?: 0)
                }
            } else {
                emptyMap()
            }
            // Drop the answer if the user moved a volume while it was on its way.
            val stale = SystemClock.elapsedRealtime() - lastVolumeChangeAt < 2_000
            if (active === s && !stale) {
                _session.update { it?.copy(groupVolume = group, speakerVolumes = speakers, isMuted = muted) }
            }
        }
    }

    // ─── Following the phone ──────────────────────────────────────────────

    private val localListener = object : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            val s = active ?: return
            if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO ||
                reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT
            ) {
                s.lastLocalAutoTransitionAt = now()
                return
            }
            if (isFollowing(s)) return
            if (s.skipping) {
                s.skipping = false
                scheduleSync(s, jump = false)
                return
            }
            val inRun = now() - s.lastSkipAt < SKIP_RUN_MS
            s.lastSkipAt = now()
            if (inRun && !s.quietForSkips && engine.masterPlayer.playWhenReady) {
                // The speaker should not start every song that is being skipped past.
                s.quietForSkips = true
                s.lastPlayPauseCommandAt = now()
                command(s) { pauseSonos(s) }
            }
            if (inRun) s.lastPlayPauseCommandAt = now()
            scheduleSync(s, jump = true, waitMs = if (inRun) SKIP_RUN_DEBOUNCE_MS else SYNC_DEBOUNCE_MS)
        }

        override fun onTimelineChanged(timeline: Timeline, reason: Int) {
            val s = active ?: return
            if (isFollowing(s)) return
            if (reason == Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED) scheduleSync(s, jump = false)
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            val s = active ?: return
            if (isFollowing(s) || reason != Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST) return
            s.lastPlayPauseCommandAt = now()
            // Starting waits for the queue to be right, or the old song plays for a moment. A sync that
            // is already running may have passed the play state, so this asks for one more after it.
            if (playWhenReady && s.syncJob?.isActive == true) {
                scheduleSync(s, jump = false)
                return
            }
            // A pause goes out right away, also in the middle of a sync: the order of the lock keeps it last.
            command(s) { applyPlayState(s) }
        }

        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo,
            reason: Int
        ) {
            val s = active ?: return
            if (isFollowing(s) || reason != Player.DISCONTINUITY_REASON_SEEK) return
            if (oldPosition.mediaItem?.mediaId != newPosition.mediaItem?.mediaId) return
            s.lastTrackCommandAt = now()
            command(s) { seekSonos(s, newPosition.positionMs) }
        }
    }

    private fun attachTo(player: Player) {
        if (observedPlayer === player) return
        observedPlayer?.removeListener(localListener)
        player.addListener(localListener)
        observedPlayer = player
    }

    private fun detach() {
        observedPlayer?.removeListener(localListener)
        observedPlayer = null
    }

    private fun isFollowing(s: ActiveSession) = s.following || now() < s.resumedUntil

    private inline fun followLocal(s: ActiveSession, block: (Player) -> Unit) {
        s.following = true
        try {
            block(engine.masterPlayer)
        } finally {
            s.following = false
        }
    }

    private fun command(s: ActiveSession, block: suspend () -> Unit) {
        scope.launch {
            commandMutex.withLock {
                if (active === s) withContext(NonCancellable) { runCatching { block() }.onFailure(::report) }
            }
        }
    }

    private fun scheduleSync(s: ActiveSession, jump: Boolean, waitMs: Long = SYNC_DEBOUNCE_MS) {
        s.pendingJump = s.pendingJump || jump
        s.syncJob?.cancel()
        val generation = ++s.syncGeneration
        s.syncJob = scope.launch {
            delay(waitMs)
            withContext(NonCancellable) {
                commandMutex.withLock {
                    // A newer request behind this one reads the phone when it is its turn.
                    if (active !== s || generation != s.syncGeneration) return@withLock
                    val wantJump = s.pendingJump
                    s.pendingJump = false
                    runCatching { syncNow(s, wantJump, forceReset = false) }.onFailure(::report)
                }
            }
        }
    }

    private fun readLocal(): LocalState? {
        val player = engine.masterPlayer
        val item = player.currentMediaItem ?: return null
        val timeline = player.currentTimeline
        val ids = ArrayList<String>()
        val spotify = HashMap<String, SpotifyItem>()
        val window = Timeline.Window()
        var index = player.currentMediaItemIndex
        while (index != C.INDEX_UNSET && index < timeline.windowCount && ids.size <= MAX_UPCOMING) {
            val mediaItem = timeline.getWindow(index, window).mediaItem
            ids += mediaItem.mediaId
            SpotifyIds.item(mediaItem.localConfiguration?.uri)?.let { spotify[mediaItem.mediaId] = it }
            index = timeline.getNextWindowIndex(index, Player.REPEAT_MODE_OFF, player.shuffleModeEnabled)
        }
        return LocalState(ids, item.mediaId, player.currentPosition, player.playWhenReady, player.isPlaying, spotify)
    }

    /** The Spotify songs and episodes in the whole phone queue, by media id. */
    private fun spotifyTracksInPlayer(): Map<String, SpotifyItem> {
        val player = engine.masterPlayer
        return (0 until player.mediaItemCount).mapNotNull { index ->
            val item = player.getMediaItemAt(index)
            SpotifyIds.item(item.localConfiguration?.uri)?.let { item.mediaId to it }
        }.toMap()
    }

    /** Spotify songs can only play on the Sonos: without it the phone would play minutes of silence. */
    private fun dropSpotifySongs() {
        val player = engine.masterPlayer
        for (index in player.mediaItemCount - 1 downTo 0) {
            if (SpotifyIds.item(player.getMediaItemAt(index).localConfiguration?.uri) != null) player.removeMediaItem(index)
        }
    }

    /**
     * Makes the Sonos play what the phone plays. Reuses what is already on the Sonos queue
     * where possible, so editing the upcoming songs never interrupts the current one.
     */
    private suspend fun syncNow(s: ActiveSession, jump: Boolean, forceReset: Boolean) {
        s.appendJob?.cancel()
        // Mod: first take over what another app changed in the speaker's queue since the last check, so the song
        // numbers below are the speaker's (a skip right after a move there would seek the wrong song).
        if (!forceReset && s.queue.isNotEmpty() && s.lastResetAt > 0) {
            runCatching { adoptSpeakerQueue(s) }
            if (active !== s) return
        }
        val generation = s.syncGeneration
        val local = readLocal() ?: return
        val resolved = resolver.resolve(local.upcomingIds, local.spotifyTracks)
        // The phone moved on during the lookup; the sync that caused is next in line.
        if (generation != s.syncGeneration) return
        val current = resolved[local.currentMediaId]
        if (current == null) {
            handleUnplayable(s)
            return
        }
        s.skipStreak = 0
        val upcoming = local.upcomingIds.drop(1).mapNotNull { resolved[it] }

        if (!forceReset && s.queue.isNotEmpty()) {
            val media = avt(s, "GetMediaInfo")["CurrentURI"].orEmpty()
            val position = avt(s, "GetPositionInfo")
            var index = (position["Track"]?.toIntOrNull() ?: 0) - 1
            if (media == s.group.queueUri && index in s.queue.indices) {
                if (s.queue[index].mediaId != current.mediaId) {
                    val found = nearestIndexOf(s.queue, current.mediaId, index)
                    if (found >= 0) {
                        s.lastTrackCommandAt = now()
                        avt(s, "Seek", "Unit" to "TRACK_NR", "Target" to found + 1)
                        index = found
                        if (local.positionMs > 1_500) seekSonos(s, local.positionMs)
                    } else {
                        index = -1
                    }
                } else if (jump && abs(SonosSoapClient.hmsToMs(position["RelTime"]) - local.positionMs) > 2_500) {
                    s.lastTrackCommandAt = now()
                    seekSonos(s, local.positionMs)
                }
                if (index >= 0) {
                    applyPlayState(s)
                    replaceUpcoming(s, index, upcoming)
                    return
                }
            }
        }
        fullReset(s, current, upcoming, local)
    }

    private suspend fun fullReset(s: ActiveSession, current: SonosTrack, upcoming: List<SonosTrack>, local: LocalState) {
        s.lastResetAt = now()
        s.lastTrackCommandAt = now()
        val hadOtherSource = releaseOtherSource(s)
        avt(s, "RemoveAllTracksFromQueue")
        s.queue.clear()
        try {
            addToQueue(s, current)
        } catch (e: SonosException) {
            if (!isSpotify(current)) throw e
            skipRefusedSpotifySong(s, e)
            return
        }
        // A fresh queue starts at its first track, so no TRACK_NR seek is needed.
        avt(s, "SetAVTransportURI", "CurrentURI" to s.group.queueUri, "CurrentURIMetaData" to "")
        if (hadOtherSource) holdSpeaker(s)
        // Jump ahead by the time the speaker needs to start; the exact alignment follows once it plays.
        val phoneAt = readLocal()?.positionMs ?: local.positionMs
        // A quick call: if the speaker is slow to answer, alignWithPhone fixes the spot once it plays.
        val preSeeked = phoneAt > 1_500 && runCatching {
            soap.callQuick(
                s.group.coordinator.host, SonosService.AV_TRANSPORT, "Seek",
                "InstanceID" to 0, "Unit" to "REL_TIME",
                "Target" to SonosSoapClient.msToHms(phoneAt + if (local.playWhenReady) START_LEAD_MS else 0L)
            )
        }.isSuccess
        s.quietForSkips = false
        if (engine.masterPlayer.playWhenReady) {
            s.lastPlayPauseCommandAt = now()
            avt(s, "Play", "Speed" to "1")
            alignWithPhone(s)
        } else {
            // Some speakers refuse a time seek before playing; align on the next play then.
            s.alignOnPlay = phoneAt > 1_500 && !preSeeked
        }
        appendTracks(s, upcoming)
    }

    /**
     * Spotify Connect grabs a speaker back half a second after losing it, also when it was already
     * on pause, unless it got a Pause command first (measured on real speakers).
     * Returns whether something else was on the speaker.
     */
    private suspend fun releaseOtherSource(s: ActiveSession): Boolean {
        val media = avt(s, "GetMediaInfo")["CurrentURI"].orEmpty()
        if (media.isEmpty() || media == s.group.queueUri) return false
        runCatching { avt(s, "Pause") }
        delay(RELEASE_SOURCE_MS)
        return true
    }

    /**
     * Makes sure the other source really let go before we start: a Play or Seek that lands on it
     * would resume Spotify or hang. If it did come back, it gets paused and replaced once more.
     */
    private suspend fun holdSpeaker(s: ActiveSession) {
        repeat(HOLD_ATTEMPTS) {
            var retaken = false
            for (check in 1..HOLD_CHECKS) {
                delay(HOLD_CHECK_MS)
                if (avt(s, "GetMediaInfo")["CurrentURI"] != s.group.queueUri) {
                    retaken = true
                    break
                }
            }
            if (!retaken) return
            runCatching { avt(s, "Pause") }
            delay(RELEASE_SOURCE_MS)
            avt(s, "SetAVTransportURI", "CurrentURI" to s.group.queueUri, "CurrentURIMetaData" to "")
        }
    }

    /**
     * Waits until the speaker really plays, then puts it where the phone is now. The phone kept
     * playing (muted) while the Sonos buffered, so the music continues from the same spot.
     */
    private suspend fun alignWithPhone(s: ActiveSession) {
        s.alignOnPlay = false
        val player = engine.masterPlayer
        val mediaId = player.currentMediaItem?.mediaId
        val deadline = now() + PLAY_START_TIMEOUT_MS
        while (now() < deadline) {
            // Paused or skipped while the speaker was starting: do not hold up what comes next.
            if (!player.playWhenReady) {
                s.alignOnPlay = true
                return
            }
            if (player.currentMediaItem?.mediaId != mediaId) return
            if (avt(s, "GetTransportInfo")["CurrentTransportState"] == "PLAYING") break
            delay(120)
        }
        val phoneAt = readLocal()?.positionMs ?: return
        if (phoneAt < 1_500) return
        val sonosAt = SonosSoapClient.hmsToMs(avt(s, "GetPositionInfo")["RelTime"])
        if (abs(sonosAt - phoneAt) < ALIGN_TOLERANCE_MS) return
        runCatching { seekSonos(s, phoneAt + SEEK_LEAD_MS) }
        s.lastTrackCommandAt = now()
    }

    private suspend fun replaceUpcoming(s: ActiveSession, index: Int, wanted: List<SonosTrack>) {
        val existing = s.queue.subList(index + 1, s.queue.size).map { it.mediaId }
        var same = 0
        while (same < existing.size && same < wanted.size && existing[same] == wanted[same].mediaId) same++
        if (same == existing.size && same == wanted.size) return
        if (same < existing.size) {
            avt(
                s, "RemoveTrackRangeFromQueue",
                "UpdateID" to 0,
                "StartingIndex" to index + 2 + same,
                "NumberOfTracks" to existing.size - same
            )
            s.queue.subList(index + 1 + same, s.queue.size).clear()
            saveSession(s)
        }
        appendTracks(s, wanted.drop(same))
    }

    /** Adds the next two songs right away and the rest in the background. */
    private suspend fun appendTracks(s: ActiveSession, tracks: List<SonosTrack>) {
        tracks.take(2).forEach { addOrLeaveOut(s, it) }
        val rest = tracks.drop(2)
        if (rest.isEmpty()) return
        s.appendJob = scope.launch {
            for (track in rest) {
                if (!isActive || active !== s) break
                val ok = commandMutex.withLock {
                    withContext(NonCancellable) { runCatching { addOrLeaveOut(s, track) }.onFailure(::report).isSuccess }
                }
                if (!ok) break
            }
        }
    }

    private fun isSpotify(track: SonosTrack) = track.uri.startsWith("spotify%3a")

    /**
     * A Spotify song the speaker refuses (no Premium, Spotify not linked in the Sonos app) stays out of its queue, so
     * the songs after it still go on. When the phone gets to it, [skipRefusedSpotifySong] says why and moves on.
     */
    private suspend fun addOrLeaveOut(s: ActiveSession, track: SonosTrack) {
        try {
            addToQueue(s, track)
        } catch (e: SonosException) {
            if (!isSpotify(track)) throw e
            Timber.tag(TAG).w("Spotify song refused by the speaker: UPnP ${e.upnpCode}")
        }
    }

    private suspend fun skipRefusedSpotifySong(s: ActiveSession, error: SonosException) {
        toast(context.getString(R.string.spotify_sonos_refused, error.upnpCode?.toString() ?: "?"))
        // The usual note says the song is not on Navidrome, which is not the reason here.
        s.skipStreak = maxOf(s.skipStreak, 1)
        handleUnplayable(s)
    }

    private suspend fun addToQueue(s: ActiveSession, track: SonosTrack) {
        avt(
            s, "AddURIToQueue",
            "EnqueuedURI" to track.uri,
            "EnqueuedURIMetaData" to track.metadata,
            "DesiredFirstTrackNumberEnqueued" to 0,
            "EnqueueAsNext" to 0
        )
        s.queue += track
        saveSession(s)
    }

    /** Puts the speaker in the play state the phone is in now, not in the one it had when a sync started. */
    private suspend fun applyPlayState(s: ActiveSession) {
        val state = avt(s, "GetTransportInfo")["CurrentTransportState"].orEmpty()
        s.lastPlayPauseCommandAt = now()
        s.quietForSkips = false
        when (playStateCommand(engine.masterPlayer.playWhenReady, state)) {
            "Play" -> {
                avt(s, "Play", "Speed" to "1")
                if (s.alignOnPlay) alignWithPhone(s)
            }
            "Pause" -> pauseSonos(s)
        }
    }

    private suspend fun handleUnplayable(s: ActiveSession) {
        val player = engine.masterPlayer
        val title = player.currentMediaItem?.mediaMetadata?.title?.toString().orEmpty()
        if (skipUnavailableSongs && s.skipStreak < MAX_SKIP_STREAK && player.hasNextMediaItem()) {
            if (s.skipStreak == 0) toast(context.getString(R.string.sonos_msg_skipped, title))
            s.skipStreak++
            // The resulting transition triggers the next sync, without restarting the Sonos.
            s.skipping = true
            player.seekToNextMediaItem()
            s.skipping = false
        } else {
            s.skipStreak = 0
            followLocal(s) { it.pause() }
            runCatching { pauseSonos(s) }
            toast(context.getString(R.string.sonos_msg_stopped, title))
        }
    }

    private suspend fun pauseSonos(s: ActiveSession) {
        // Pausing an already stopped speaker returns UPnP 701; that is fine.
        runCatching { avt(s, "Pause") }.onFailure { if ((it as? SonosException)?.upnpCode != 701) throw it }
    }

    private suspend fun seekSonos(s: ActiveSession, positionMs: Long) {
        avt(s, "Seek", "Unit" to "REL_TIME", "Target" to SonosSoapClient.msToHms(positionMs))
    }

    // ─── Following the Sonos ──────────────────────────────────────────────

    private fun startPolling(s: ActiveSession) {
        s.pollJob = scope.launch {
            var tick = 0
            var failures = 0
            while (isActive && active === s) {
                val ok = commandMutex.withLock {
                    if (active !== s) return@withLock true
                    runCatching { pollOnce(s, tick) }
                        .onFailure { Timber.tag(TAG).w(it, "Sonos poll failed") }
                        .isSuccess
                }
                failures = if (ok) 0 else failures + 1
                if (failures >= MAX_POLL_FAILURES) {
                    endSession(R.string.sonos_msg_lost, s.group.coordinator.name, pauseLocal = true)
                    break
                }
                tick++
                delay(POLL_INTERVAL_MS)
            }
        }
    }

    private suspend fun pollOnce(s: ActiveSession, tick: Int) {
        val transport = avt(s, "GetTransportInfo")["CurrentTransportState"].orEmpty()
        val position = avt(s, "GetPositionInfo")
        // Read right away: every further call to the speaker would make the comparison less exact.
        val phoneAtSample = engine.masterPlayer.currentPosition
        val index = (position["Track"]?.toIntOrNull() ?: 0) - 1
        val trackUri = position["TrackURI"].orEmpty()
        val relMs = SonosSoapClient.hmsToMs(position["RelTime"])
        s.transportState = transport
        s.positionMs = relMs
        _session.update { it?.copy(isPlaying = transport == "PLAYING" || transport == "TRANSITIONING") }

        // Only once our queue is on the speaker can someone else take it over.
        val settled = s.lastResetAt > 0 && now() - s.lastResetAt > TAKEOVER_GRACE_MS
        // A track outside our queue usually means the TV or another app took over: check right away.
        if (settled && (tick % 2 == 0 || index !in s.queue.indices)) {
            val media = avt(s, "GetMediaInfo")["CurrentURI"].orEmpty()
            if (media != s.group.queueUri) {
                endSession(R.string.sonos_msg_taken_over, s.group.coordinator.name, pauseLocal = true)
                return
            }
        }
        if (tick % 3 == 0) refreshVolumes(s)
        // Grouping or ungrouping in the Sonos app shows here within a few seconds.
        if (tick % GROUP_POLL_TICKS == GROUP_POLL_TICKS - 1) {
            runCatching { withContext(Dispatchers.Default) { discovery.readGroups(s.group.coordinator.host) } }.onSuccess(::applyGroups)
        }
        if (active !== s) return
        val stallBusy = now() - s.lastTrackCommandAt < TRACK_COMMAND_GRACE_MS || s.syncJob?.isActive == true
        if (handleStalledSpeaker(s, transport, relMs, index, stallBusy)) return

        if (index !in s.queue.indices) return
        val busy = now() - s.lastTrackCommandAt < TRACK_COMMAND_GRACE_MS || s.syncJob?.isActive == true
        // Mod: another app that follows this speaker (or the Sonos app) moved or took out songs: take that over.
        if (settled && !busy && tick % QUEUE_CHECK_TICKS == QUEUE_CHECK_TICKS - 1 && adoptSpeakerQueue(s)) return
        if (settled && !busy && !sameStream(s.queue[index].uri, trackUri)) {
            // The queue was edited in the Sonos app, so our copy is off: rebuild it from the phone.
            s.queue.clear()
            scheduleSync(s, jump = false)
            return
        }
        val local = readLocal() ?: return
        val sonosId = s.queue[index].mediaId
        if (local.currentMediaId == sonosId) s.resumedUntil = 0L
        if (local.currentMediaId != sonosId) {
            if (busy) return
            val localIndex = s.queue.indexOfFirst { it.mediaId == local.currentMediaId }
            val autoAdvancedRecently = now() - s.lastLocalAutoTransitionAt < AUTO_ADVANCE_GRACE_MS
            when {
                // The phone finished the song a moment before the speakers did.
                autoAdvancedRecently && localIndex == index + 1 && transport == "PLAYING" -> Unit
                // The phone moved on by itself (end of queue, repeat): bring the Sonos along.
                autoAdvancedRecently -> scheduleSync(s, jump = true)
                // Changed on the Sonos side (Sonos app, buttons on the speaker): follow it.
                else -> followTrack(s, sonosId, relMs)
            }
            return
        }

        val playPauseRecent = now() - s.lastPlayPauseCommandAt < PLAY_PAUSE_GRACE_MS
        if (!playPauseRecent) {
            if (transport == "PLAYING" && !local.playWhenReady) followLocal(s) { it.play() }
            if ((transport == "PAUSED_PLAYBACK" || transport == "STOPPED") && local.playWhenReady) {
                followLocal(s) { it.pause() }
            }
        }
        if (transport != "PLAYING" || !local.isPlaying || busy) {
            s.speakerOffset.reset()
            return
        }
        // The phone keeps the speaker's time closely, because the lyrics and the progress bar run on it.
        val offset = s.speakerOffset.add(relMs, phoneAtSample)
        if (abs(relMs - phoneAtSample) > DRIFT_LIMIT_MS) {
            followLocal(s) { it.seekTo(relMs) }
            s.speakerOffset.reset()
        } else if (offset != null && abs(offset) > SYNC_LIMIT_MS) {
            followLocal(s) { it.seekTo(it.currentPosition + offset) }
            s.speakerOffset.reset()
        }
    }

    /**
     * Mod: the speaker's queue was changed by someone else: another app that follows this speaker (Keep playing this),
     * or the Sonos app. A move or a removal is taken over, on the phone too, so its queue shows what the speaker will
     * play (Mark, 2026-12-06: moving songs in the other app, this one should keep up). Anything else (a song the phone
     * never sent) is left to the check that rebuilds the speaker's queue from the phone. True when something changed.
     */
    private suspend fun adoptSpeakerQueue(s: ActiveSession): Boolean {
        val speaker = readSpeakerQueue(s.group.coordinator.host)?.map { it.uri } ?: return false
        if (active !== s) return false
        if (speaker.size == s.queue.size && speaker.indices.all { sameTrack(s.queue[it].uri, speaker[it]) }) return false
        // Not one song of ours left: another app put its own queue there (also the same album from the same server).
        if (speaker.isNotEmpty() && speaker.none { uri -> s.queue.any { sameTrack(it.uri, uri) } }) {
            endSession(R.string.sonos_msg_taken_over, s.group.coordinator.name, pauseLocal = true)
            return true
        }
        val left = s.queue.toMutableList()
        val order = speaker.map { uri ->
            left.firstOrNull { sameTrack(it.uri, uri) }?.also { left.remove(it) } ?: return false
        }
        s.queue.clear()
        s.queue += order
        saveSession(s)
        followLocal(s) { player ->
            val current = player.currentMediaItemIndex
            if (current == C.INDEX_UNSET) return@followLocal
            // Taken out on the speaker: out of the phone's upcoming songs too.
            for (gone in left) {
                val at = (current + 1 until player.mediaItemCount).firstOrNull { player.getMediaItemAt(it).mediaId == gone.mediaId }
                if (at != null) player.removeMediaItem(at)
            }
            // The rest in the speaker's order, right after the song that plays.
            val playing = player.currentMediaItem?.mediaId ?: return@followLocal
            val wanted = order.map { it.mediaId }
            val from = wanted.indexOf(playing).takeIf { it >= 0 } ?: return@followLocal
            var place = player.currentMediaItemIndex + 1
            for (id in wanted.drop(from + 1)) {
                val at = (place until player.mediaItemCount).firstOrNull { player.getMediaItemAt(it).mediaId == id } ?: continue
                if (at != place) player.moveMediaItem(at, place)
                place++
            }
        }
        return true
    }

    /**
     * The speaker says it plays, but its time stands still: it cannot fetch the song, mostly because Navidrome is out
     * of reach. The phone then stops too instead of acting as if music plays, and says why. True when it stopped.
     */
    private suspend fun handleStalledSpeaker(s: ActiveSession, transport: String, relMs: Long, index: Int, busy: Boolean): Boolean {
        val saysPlaying = transport == "PLAYING" || transport == "TRANSITIONING"
        if (!saysPlaying || busy || relMs != s.lastSpeakerMs) {
            if (relMs != s.lastSpeakerMs || !saysPlaying) s.stallHandled = false
            s.lastSpeakerMs = relMs
            s.speakerMovedAt = now()
            return false
        }
        if (s.stallHandled || now() - s.speakerMovedAt < STALL_MS) return false
        val local = readLocal() ?: return false
        if (!local.playWhenReady) return false
        s.stallHandled = true
        val uri = s.queue.getOrNull(index)?.uri
        val serverDown = uri != null && uri.startsWith("http") && !canReach(uri)
        Timber.tag(TAG).w("Speaker stood still at %d ms for %d ms, server reachable: %s", relMs, now() - s.speakerMovedAt, !serverDown)
        s.lastPlayPauseCommandAt = now()
        followLocal(s) { it.pause() }
        runCatching { avt(s, "Pause") }
        toast(context.getString(if (serverDown) R.string.sonos_msg_server_unreachable else R.string.sonos_msg_stalled))
        return true
    }

    /** Whether the phone can fetch the first byte of a song. Never logs the address: it holds the login. */
    private suspend fun canReach(uri: String): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val connection = java.net.URL(uri).openConnection() as java.net.HttpURLConnection
            try {
                connection.connectTimeout = REACH_TIMEOUT_MS
                connection.readTimeout = REACH_TIMEOUT_MS
                connection.setRequestProperty("Range", "bytes=0-0")
                connection.responseCode in 200..399
            } finally {
                connection.disconnect()
            }
        }.getOrDefault(false)
    }

    private fun followTrack(s: ActiveSession, mediaId: String, positionMs: Long) {
        val player = engine.masterPlayer
        val current = player.currentMediaItemIndex
        val target = (0 until player.mediaItemCount)
            .filter { player.getMediaItemAt(it).mediaId == mediaId }
            .minByOrNull { abs(it - current) } ?: return
        followLocal(s) { it.seekTo(target, positionMs) }
    }

    // ─── Helpers ──────────────────────────────────────────────────────────

    private suspend fun avt(s: ActiveSession, action: String, vararg args: Pair<String, Any>): Map<String, String> =
        soap.call(s.group.coordinator.host, SonosService.AV_TRANSPORT, action, "InstanceID" to 0, *args)

    /**
     * The speakers are only reachable on the home network. Without Wi-Fi (or Ethernet) a tap would wait for a timeout
     * and show a socket error, so it says why instead. A VPN such as Tailscale on top of Wi-Fi is fine: Android lists
     * the Wi-Fi network next to it.
     */
    private fun explainIfNoHomeNetwork(): Boolean {
        val onHomeNetwork = hasHomeNetwork()
        _onHomeNetwork.value = onHomeNetwork
        if (!onHomeNetwork) toast(context.getString(R.string.sonos_msg_no_wifi))
        return onHomeNetwork
    }

    private fun hasHomeNetwork(): Boolean {
        val connectivity = context.getSystemService(android.net.ConnectivityManager::class.java) ?: return true
        return runCatching {
            @Suppress("DEPRECATION")
            connectivity.allNetworks.any { network ->
                val caps = connectivity.getNetworkCapabilities(network) ?: return@any false
                caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) ||
                    caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_ETHERNET)
            }
        }.getOrDefault(true)
    }

    /** Follows Wi-Fi and Ethernet coming and going, so the Connect panel can say the rooms need the home Wi-Fi. */
    private fun watchHomeNetwork() {
        val connectivity = context.getSystemService(android.net.ConnectivityManager::class.java) ?: return
        val homeNetworks = java.util.Collections.synchronizedSet(HashSet<android.net.Network>())
        val request = android.net.NetworkRequest.Builder()
            .addTransportType(android.net.NetworkCapabilities.TRANSPORT_WIFI)
            .addTransportType(android.net.NetworkCapabilities.TRANSPORT_ETHERNET)
            // A home network without internet still reaches the speakers.
            .removeCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
        runCatching {
            connectivity.registerNetworkCallback(request, object : android.net.ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: android.net.Network) {
                    homeNetworks += network
                    _onHomeNetwork.value = true
                }

                override fun onLost(network: android.net.Network) {
                    homeNetworks -= network
                    _onHomeNetwork.value = homeNetworks.isNotEmpty()
                }
            })
        }.onFailure { Timber.tag(TAG).w(it, "Cannot follow the Wi-Fi state") }
        _onHomeNetwork.value = hasHomeNetwork()
    }

    private fun report(error: Throwable) {
        // A newer volume or sync request replaced this one; that is not a failure.
        if (error is CancellationException) return
        Timber.tag(TAG).w(error, "Sonos command failed")
        val detail = (error as? SonosException)?.upnpCode?.let { "UPnP $it" } ?: error.message.orEmpty()
        toast(context.getString(R.string.sonos_msg_failed, detail))
    }

    private fun problemMessage(problem: SonosSourceProblem): String = context.getString(
        when (problem) {
            SonosSourceProblem.NOT_LOGGED_IN -> R.string.sonos_problem_not_logged_in
            SonosSourceProblem.TAILSCALE_ADDRESS -> R.string.sonos_problem_tailscale
            SonosSourceProblem.NO_SONGS -> R.string.sonos_problem_no_songs
        }
    )

    private fun toast(text: String) {
        scope.launch { Toast.makeText(context, text, Toast.LENGTH_LONG).show() }
    }

    private fun now() = SystemClock.elapsedRealtime()

    companion object {
        private const val TAG = "SonosController"
        private const val MAX_UPCOMING = 100
        private const val MAX_SKIP_STREAK = 25
        private const val MAX_POLL_FAILURES = 8
        /** Not a whole second, so each poll lands at another moment in the speaker's second; see [SpeakerOffsetEstimate]. */
        private const val POLL_INTERVAL_MS = 1_130L
        private const val SYNC_DEBOUNCE_MS = 250L
        /** Skips closer together than this are one run. */
        private const val SKIP_RUN_MS = 1_500L
        /** How long the speaker stays quiet after the last skip of a run. */
        private const val SKIP_RUN_DEBOUNCE_MS = 800L
        private const val TRACK_COMMAND_GRACE_MS = 4_000L
        private const val PLAY_PAUSE_GRACE_MS = 3_000L
        private const val AUTO_ADVANCE_GRACE_MS = 7_000L
        private const val TAKEOVER_GRACE_MS = 6_000L
        private const val DRIFT_LIMIT_MS = 2_500L
        /** Every fourth poll, about every four and a half seconds. */
        private const val GROUP_POLL_TICKS = 4
        private const val GROUP_WATCH_MS = 3_000L
        /** A followed speaker's queue is read again every this many polls, and up to this many songs. */
        private const val FOLLOW_QUEUE_TICKS = 5
        private const val FOLLOW_QUEUE_LIMIT = 500
        private const val FOLLOW_QUEUE_EDIT_QUIET_MS = 4_000L
        /** While the phone plays on a speaker, every this many polls it checks whether someone else changed the queue there. */
        private const val QUEUE_CHECK_TICKS = 4
        /** How long a paused speaker keeps its song in Connect after it was last seen playing. */
        private const val PAUSE_GRACE_MS = 120_000L
        private const val FOLLOW_POLL_MS = 1_000L
        private const val FOLLOW_DRIFT_MS = 1_500L
        private const val FOLLOW_TAP_QUIET_MS = 4_000L
        private const val FOLLOW_SKIP_QUIET_MS = 1_800L
        private const val OWN_QUIET_MS = 2_500L
        /** Longer than a speaker needs to buffer a song from the server at home. */
        private const val STALL_MS = 12_000L
        private const val REACH_TIMEOUT_MS = 3_000
        /** A lyric line that is this far off is just noticeable. */
        private const val SYNC_LIMIT_MS = 250L
        private const val WARM_UP_INTERVAL_MS = 60_000L
        private const val KEY_SESSION = "session"
        private const val KEY_FAVORITES = "favorites"
        private const val RESUME_GRACE_MS = 20_000L
        /** A speaker that is on pause only counts as still in use for this long. */
        private const val RESUME_PAUSED_WITHIN_MS = 12 * 60 * 60 * 1000L
        private const val PLAY_START_TIMEOUT_MS = 4_000L
        /** How long a speaker needs from Play to sound (measured: 0,5 to 0,6 s); the pre-seek aims that far ahead. */
        private const val START_LEAD_MS = 550L
        private const val RELEASE_SOURCE_MS = 300L
        /** Spotify came back after 0,5 to 0,6 s in every measurement, so watch a bit longer than that. */
        private const val HOLD_CHECK_MS = 150L
        private const val HOLD_CHECKS = 5
        private const val HOLD_ATTEMPTS = 3
        private const val SEEK_LEAD_MS = 250L
        private const val ALIGN_TOLERANCE_MS = 1_200L
        /** Volume changes closer together than this count as one drag or run of key presses. */
        private const val VOLUME_GESTURE_MS = 1_500L

        /**
         * What the speaker needs to match the phone, or null when it already does. A speaker that
         * is starting reports TRANSITIONING: it counts as playing, and takes a Pause at once.
         */
        internal fun playStateCommand(wantPlaying: Boolean, transport: String): String? {
            val going = transport == "PLAYING" || transport == "TRANSITIONING"
            return when {
                wantPlaying && !going -> "Play"
                !wantPlaying && going -> "Pause"
                else -> null
            }
        }

        /**
         * Whether the speaker plays the stream we queued. Compares the Subsonic song id only,
         * because a speaker may hand the URL back with other encoding or parameter order.
         * When either id is unknown it assumes a match rather than rebuilding for nothing.
         */
        /**
         * Mod: whether a song in a speaker's queue is the one the phone sent: the same address, the same Navidrome song, or
         * one address inside the other (the speaker wraps a Spotify song in its own prefix and options).
         */
        internal fun sameTrack(queued: String, reported: String): Boolean {
            if (queued == reported) return true
            val a = subsonicId(queued)
            val b = subsonicId(reported)
            if (a != null && b != null) {
                // The same song sent by another app on the same Navidrome is not ours: its login salt (s) and app name
                // (c) differ. Without that the other app taking the speaker over would look like a moved queue.
                return a == b && listOf("s", "c").all { key ->
                    val x = queryParam(queued, key)
                    val y = queryParam(reported, key)
                    x == null || y == null || x == y
                }
            }
            val core = queued.substringBefore('?')
            return core.length > 8 && reported.contains(core)
        }

        private fun queryParam(uri: String, key: String): String? =
            uri.substringAfter('?', "").substringBefore('#').split('&').firstNotNullOfOrNull { part ->
                val (k, v) = part.split('=', limit = 2).let { it[0].removePrefix("amp;") to it.getOrElse(1) { "" } }
                if (k == key) v else null
            }

        internal fun sameStream(queued: String, reported: String): Boolean {
            if (reported.isBlank()) return true
            val a = subsonicId(queued) ?: return true
            val b = subsonicId(reported) ?: return true
            return a == b
        }

        internal fun subsonicId(uri: String): String? {
            val query = uri.substringAfter('?', "").substringBefore('#')
            if (query.isEmpty()) return null
            return query.split('&').firstNotNullOfOrNull { part ->
                val (key, value) = part.split('=', limit = 2).let { it[0] to it.getOrElse(1) { "" } }
                if (key == "id" || key == "amp;id") java.net.URLDecoder.decode(value, "UTF-8").ifBlank { null } else null
            }
        }

        /**
         * Spreads a group volume over the rooms in proportion to [base], so the average lands on
         * [groupVolume]. A room that hits 100 stops there and the others keep rising; rooms that
         * were all silent move together.
         */
        internal fun groupVolumeTargets(base: Map<String, Int>, groupVolume: Int): Map<String, Int> {
            val target = groupVolume.coerceIn(0, 100).toDouble()
            val quietest = base.values.filter { it > 0 }.minOrNull() ?: return base.mapValues { target.roundToInt() }
            fun spread(factor: Double) = base.mapValues { (_, v) -> (v * factor).coerceIn(0.0, 100.0) }
            var low = 0.0
            var high = 100.0 / quietest
            repeat(40) {
                val mid = (low + high) / 2
                if (spread(mid).values.average() < target) low = mid else high = mid
            }
            return spread(high).mapValues { it.value.roundToInt() }
        }

        /** Index of [mediaId] in [queue] closest to [around], or -1. */
        internal fun nearestIndexOf(queue: List<SonosTrack>, mediaId: String, around: Int): Int =
            queue.indices.filter { queue[it].mediaId == mediaId }.minByOrNull { abs(it - around) } ?: -1
    }
}
