package com.lostf1sh.pixelplayeross.data.sonos

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.core.net.toUri
import androidx.media3.common.C
import androidx.media3.common.DeviceInfo
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import com.lostf1sh.pixelplayeross.data.jam.JamGuest
import com.lostf1sh.pixelplayeross.data.jam.JamWire
import com.lostf1sh.pixelplayeross.data.remote.RemotePlayerController
import com.lostf1sh.pixelplayeross.data.remote.RemoteSessionState
import java.util.concurrent.CopyOnWriteArraySet
import kotlin.math.roundToInt

/**
 * The player the media session shows to Android. While a Sonos group plays it reports a remote
 * device with the group volume, so the phone's volume keys, its volume bar and Drip's island
 * work on the speakers, also with the app in the background or the screen off. The same for another phone that plays
 * as remote player, in its own volume steps.
 */
@OptIn(UnstableApi::class)
class SonosSessionPlayer(
    val wrapped: Player,
    private val sonos: SonosController,
    private val output: SonosOutputRoute,
    private val remotePlayer: RemotePlayerController,
    /** Mod: the Jam this phone is a guest in, shown and worked like a followed speaker. */
    private val jam: JamGuest
) : ForwardingPlayer(wrapped) {

    private val sessionListeners = CopyOnWriteArraySet<Player.Listener>()

    override fun addListener(listener: Player.Listener) {
        super.addListener(listener)
        sessionListeners += listener
    }

    override fun removeListener(listener: Player.Listener) {
        super.removeListener(listener)
        sessionListeners -= listener
    }

    // ─── Mod: a followed speaker (Keep playing this) ──────────────────────

    private val followed: FollowedSpeaker? get() = sonos.followed.value
    /** Mod: the Jam this phone is a guest in, while it is in one. */
    private val jamNow: JamGuest.State? get() = jam.state.value.takeIf { it.inJam }
    /** Something else plays and the phone only shows and works it: a followed speaker or a Jam as guest. */
    private val foreign: Boolean get() = followed != null || jamNow != null
    private val main = Handler(Looper.getMainLooper())
    private var toldFollowing = false

    /** Something of the phone's own player changed while following: say the speaker's state again right after. */
    private val ownPlayerListener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            if (foreign) main.post { if (foreign) tellFollowState() }
            // Mod: in a Jam as guest the phone's own music waits, paused.
            if (jamNow != null && events.contains(Player.EVENT_IS_PLAYING_CHANGED) && player.isPlaying) main.post { if (jamNow != null) wrapped.pause() }
        }
    }

    init {
        sonos.onFollowChanged = { tellFollowState() }
        jam.onChanged = {
            if (jamNow != null && wrapped.playWhenReady) wrapped.pause()
            tellFollowState()
        }
        wrapped.addListener(ownPlayerListener)
    }

    /** Tells the session what the followed speaker plays now, or, when following ended, what the phone plays again. */
    private fun tellFollowState() {
        val following = foreign
        if (!following && !toldFollowing) return
        toldFollowing = following
        val metadata = mediaMetadata
        val playing = isPlaying
        val ready = playWhenReady
        val state = playbackState
        val positionInfo = positionInfo(currentPosition)
        val commands = availableCommands
        sessionListeners.forEach {
            it.onAvailableCommandsChanged(commands)
            it.onMediaMetadataChanged(metadata)
            it.onPlayWhenReadyChanged(ready, Player.PLAY_WHEN_READY_CHANGE_REASON_REMOTE)
            it.onPlaybackStateChanged(state)
            it.onIsPlayingChanged(playing)
            it.onPositionDiscontinuity(positionInfo, positionInfo, Player.DISCONTINUITY_REASON_SEEK)
        }
    }

    private fun positionInfo(positionMs: Long) = Player.PositionInfo(
        null, super.getCurrentMediaItemIndex(), super.getCurrentMediaItem(), null, super.getCurrentPeriodIndex(),
        positionMs, positionMs, C.INDEX_UNSET, C.INDEX_UNSET
    )

    private fun followedMetadata(f: FollowedSpeaker): MediaMetadata = MediaMetadata.Builder()
        .setTitle(f.now.title.ifEmpty { f.group.displayName })
        .setArtist(f.now.artist.ifEmpty { null })
        .setAlbumTitle(f.now.album.ifEmpty { null })
        .setArtworkUri(f.now.art?.toUri())
        .setIsPlayable(true)
        .build()

    /** Mod: what the host of the Jam plays, with the cover it sent. */
    private fun jamMetadata(j: JamGuest.State): MediaMetadata = MediaMetadata.Builder()
        .setTitle(j.song?.title ?: j.host)
        .setArtist(j.song?.artist?.ifEmpty { null })
        .setAlbumTitle(j.song?.album?.ifEmpty { null })
        .setArtworkUri(j.song?.let { jam.covers.value[it.id] })
        .setIsPlayable(true)
        .build()

    private fun jamPosition(j: JamGuest.State) = j.positionAt(SystemClock.elapsedRealtime())

    /**
     * A button for the Jam's host. When the host does not let guests control playback nothing changes there, but the
     * app's own controller already shows the press: the session says the real state again right after.
     */
    private fun jamDo(what: String, positionMs: Long? = null) {
        if (!jam.command(what, positionMs)) main.post { tellFollowState() }
    }

    private fun jamDuration(j: JamGuest.State) = j.song?.durationMs?.takeIf { it > 0 }

    override fun getMediaMetadata(): MediaMetadata =
        followed?.let(::followedMetadata) ?: jamNow?.let(::jamMetadata) ?: super.getMediaMetadata()

    override fun isPlaying(): Boolean =
        followed?.let { it.now.state == SpeakerNow.State.Playing } ?: jamNow?.playing ?: super.isPlaying()

    override fun getPlayWhenReady(): Boolean =
        followed?.let { it.now.state == SpeakerNow.State.Playing } ?: jamNow?.playing ?: super.getPlayWhenReady()

    override fun getPlaybackState(): Int = if (foreign) Player.STATE_READY else super.getPlaybackState()

    override fun getPlaybackSuppressionReason(): Int =
        if (foreign) Player.PLAYBACK_SUPPRESSION_REASON_NONE else super.getPlaybackSuppressionReason()

    override fun isLoading(): Boolean = if (foreign) false else super.isLoading()

    override fun getCurrentPosition(): Long =
        followed?.positionAt(SystemClock.elapsedRealtime()) ?: jamNow?.let(::jamPosition) ?: super.getCurrentPosition()

    override fun getContentPosition(): Long =
        followed?.positionAt(SystemClock.elapsedRealtime()) ?: jamNow?.let(::jamPosition) ?: super.getContentPosition()

    override fun getBufferedPosition(): Long = followed?.let { f -> f.now.durationMs.takeIf { it > 0 } ?: f.positionAt(SystemClock.elapsedRealtime()) }
        ?: jamNow?.let { j -> jamDuration(j) ?: jamPosition(j) }
        ?: super.getBufferedPosition()

    override fun getContentBufferedPosition(): Long = if (foreign) bufferedPosition else super.getContentBufferedPosition()

    override fun getDuration(): Long = followed?.let { f -> f.now.durationMs.takeIf { it > 0 } ?: C.TIME_UNSET }
        ?: jamNow?.let { j -> jamDuration(j) ?: C.TIME_UNSET }
        ?: super.getDuration()

    override fun getContentDuration(): Long = if (foreign) duration else super.getContentDuration()

    override fun play() = when {
        sonos.isFollowingSpeaker -> sonos.followSetPlaying(true)
        jamNow != null -> jamDo(JamWire.Do.PLAY)
        else -> super.play()
    }

    override fun pause() = when {
        sonos.isFollowingSpeaker -> sonos.followSetPlaying(false)
        jamNow != null -> jamDo(JamWire.Do.PAUSE)
        else -> super.pause()
    }

    override fun setPlayWhenReady(playWhenReady: Boolean) = when {
        sonos.isFollowingSpeaker -> sonos.followSetPlaying(playWhenReady)
        jamNow != null -> jamDo(if (playWhenReady) JamWire.Do.PLAY else JamWire.Do.PAUSE)
        else -> super.setPlayWhenReady(playWhenReady)
    }

    override fun seekTo(positionMs: Long) = when {
        sonos.isFollowingSpeaker -> sonos.followSeek(positionMs)
        jamNow != null -> jamDo(JamWire.Do.SEEK, positionMs.coerceAtLeast(0))
        else -> super.seekTo(positionMs)
    }

    override fun seekTo(mediaItemIndex: Int, positionMs: Long) {
        if (sonos.isFollowingSpeaker && mediaItemIndex == super.getCurrentMediaItemIndex()) return sonos.followSeek(positionMs)
        // Mod: in a Jam as guest only the host's song moves; the phone's own queue stays where it waits.
        if (jamNow != null) { if (mediaItemIndex == super.getCurrentMediaItemIndex()) jamDo(JamWire.Do.SEEK, positionMs.coerceAtLeast(0)); return }
        ownMusic(null)
        super.seekTo(mediaItemIndex, positionMs)
    }

    override fun seekToDefaultPosition(mediaItemIndex: Int) {
        if (jamNow != null) return
        ownMusic(null)
        super.seekToDefaultPosition(mediaItemIndex)
    }

    override fun seekToNext() = when {
        sonos.isFollowingSpeaker -> sonos.followSkip(next = true)
        jamNow != null -> jamDo(JamWire.Do.NEXT)
        else -> super.seekToNext()
    }

    override fun seekToNextMediaItem() = when {
        sonos.isFollowingSpeaker -> sonos.followSkip(next = true)
        jamNow != null -> jamDo(JamWire.Do.NEXT)
        else -> super.seekToNextMediaItem()
    }

    override fun seekToPrevious() = when {
        sonos.isFollowingSpeaker -> sonos.followSkip(next = false)
        jamNow != null -> jamDo(JamWire.Do.PREV)
        else -> super.seekToPrevious()
    }

    override fun seekToPreviousMediaItem() = when {
        sonos.isFollowingSpeaker -> sonos.followSkip(next = false)
        jamNow != null -> jamDo(JamWire.Do.PREV)
        else -> super.seekToPreviousMediaItem()
    }

    override fun setMediaItem(mediaItem: MediaItem) { if (ownMusic(mediaItem)) super.setMediaItem(mediaItem) }

    override fun setMediaItem(mediaItem: MediaItem, resetPosition: Boolean) { if (ownMusic(mediaItem)) super.setMediaItem(mediaItem, resetPosition) }

    override fun setMediaItem(mediaItem: MediaItem, startPositionMs: Long) { if (ownMusic(mediaItem)) super.setMediaItem(mediaItem, startPositionMs) }

    override fun setMediaItems(mediaItems: MutableList<MediaItem>) { if (ownMusic(mediaItems.firstOrNull())) super.setMediaItems(mediaItems) }

    override fun setMediaItems(mediaItems: MutableList<MediaItem>, resetPosition: Boolean) {
        if (ownMusic(mediaItems.firstOrNull())) super.setMediaItems(mediaItems, resetPosition)
    }

    override fun setMediaItems(mediaItems: MutableList<MediaItem>, startIndex: Int, startPositionMs: Long) {
        if (ownMusic(mediaItems.getOrNull(startIndex))) super.setMediaItems(mediaItems, startIndex, startPositionMs)
    }

    /**
     * A song of the user's own while following: it plays on that speaker, so the phone stops following first. Mod: in a
     * Jam as guest it goes to the Jam instead (the host looks it up), and the phone's own queue is left as it was; false
     * then, so nothing is set here.
     */
    private fun ownMusic(picked: MediaItem?): Boolean {
        if (jamNow != null) {
            picked?.mediaId?.let { id -> jam.onOwnPick?.invoke(id) }
            return false
        }
        if (sonos.isFollowingSpeaker) sonos.playOwnMusicOnFollowed()
        return true
    }

    private var announcedRemote = false
    private var announcedRoute: String? = null
    private var announcedSteps: Int? = null

    /** Tells the session that the volume or mute changed, or that a Sonos session or its route began or ended. */
    fun onSonosVolumeChanged() {
        if (isElsewhere != announcedRemote || output.controllerId.value != announcedRoute || phone?.volumeSteps != announcedSteps) {
            announceDevice()
        }
        val volume = deviceVolume
        val muted = isDeviceMuted
        sessionListeners.forEach { it.onDeviceVolumeChanged(volume, muted) }
    }

    /**
     * Also needed right after this player takes over in the session: a new player has announced nothing yet,
     * while the session still shows what the old one told it. Without this it stays on the speakers after a disconnect.
     */
    fun announceDevice() {
        announcedRemote = isElsewhere
        announcedRoute = output.controllerId.value
        announcedSteps = phone?.volumeSteps
        val commands = availableCommands
        val info = deviceInfo
        sessionListeners.forEach {
            it.onAvailableCommandsChanged(commands)
            it.onDeviceInfoChanged(info)
        }
    }

    private val remote: SonosSessionState? get() = sonos.remoteVolume.value

    /** Another phone playing as remote player, once it has said how loud it is. */
    private val phone: RemoteSessionState? get() = remotePlayer.session.value?.takeIf { !it.isConnecting && it.volume != null }

    private val isElsewhere: Boolean get() = remote != null || phone != null

    private fun phoneSteps(state: RemoteSessionState) = state.volumeSteps.takeIf { it > 0 } ?: 15

    override fun getDeviceInfo(): DeviceInfo {
        phone?.let { state ->
            return DeviceInfo.Builder(DeviceInfo.PLAYBACK_TYPE_REMOTE)
                .setMinVolume(0)
                .setMaxVolume(phoneSteps(state))
                .build()
        }
        return if (remote != null) {
            DeviceInfo.Builder(DeviceInfo.PLAYBACK_TYPE_REMOTE)
                .setMinVolume(0)
                .setMaxVolume(100)
                .setRoutingControllerId(output.controllerId.value)
                .build()
        } else {
            super.getDeviceInfo()
        }
    }

    override fun getDeviceVolume(): Int {
        phone?.let { state -> return ((state.volume ?: 0) * phoneSteps(state) / 100f).roundToInt() }
        return remote?.let { it.groupVolume ?: 0 } ?: super.getDeviceVolume()
    }

    override fun isDeviceMuted(): Boolean = if (phone != null) false else remote?.isMuted ?: super.isDeviceMuted()

    override fun setDeviceVolume(volume: Int, flags: Int) {
        val state = phone
        when {
            state != null -> remotePlayer.setVolume((volume * 100f / phoneSteps(state)).roundToInt())
            remote != null -> sonos.setGroupVolume(volume)
            else -> super.setDeviceVolume(volume, flags)
        }
    }

    override fun increaseDeviceVolume(flags: Int) {
        when {
            phone != null -> remotePlayer.adjustVolume(up = true)
            remote != null -> sonos.adjustGroupVolume(VOLUME_STEP)
            else -> super.increaseDeviceVolume(flags)
        }
    }

    override fun decreaseDeviceVolume(flags: Int) {
        when {
            phone != null -> remotePlayer.adjustVolume(up = false)
            remote != null -> sonos.adjustGroupVolume(-VOLUME_STEP)
            else -> super.decreaseDeviceVolume(flags)
        }
    }

    override fun setDeviceMuted(muted: Boolean, flags: Int) {
        when {
            phone != null -> if (muted) remotePlayer.setVolume(0)
            remote != null -> sonos.setGroupMuted(muted)
            else -> super.setDeviceMuted(muted, flags)
        }
    }

    override fun getAvailableCommands(): Player.Commands {
        val commands = super.getAvailableCommands()
        if (!isElsewhere && followed == null) return commands
        return commands.buildUpon().apply {
            if (isElsewhere) addAll(*VOLUME_COMMANDS)
            // Mod: the followed speaker's own queue decides what is next, not the phone's.
            if (followed != null) addAll(*FOLLOW_COMMANDS)
        }.build()
    }

    override fun isCommandAvailable(command: Int): Boolean =
        (isElsewhere && command in VOLUME_COMMANDS) || (followed != null && command in FOLLOW_COMMANDS) ||
            super.isCommandAvailable(command)

    override fun hasNextMediaItem(): Boolean = followed != null || super.hasNextMediaItem()

    override fun hasPreviousMediaItem(): Boolean = followed != null || super.hasPreviousMediaItem()

    private companion object {
        const val VOLUME_STEP = 2
        val FOLLOW_COMMANDS = intArrayOf(
            Player.COMMAND_PLAY_PAUSE,
            Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM,
            Player.COMMAND_SEEK_TO_NEXT,
            Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
            Player.COMMAND_SEEK_TO_PREVIOUS,
            Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM
        )
        val VOLUME_COMMANDS = intArrayOf(
            Player.COMMAND_GET_DEVICE_VOLUME,
            Player.COMMAND_SET_DEVICE_VOLUME_WITH_FLAGS,
            Player.COMMAND_ADJUST_DEVICE_VOLUME_WITH_FLAGS
        )
    }
}
