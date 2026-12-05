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
    private val remotePlayer: RemotePlayerController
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
    private val main = Handler(Looper.getMainLooper())
    private var toldFollowing = false

    /** Something of the phone's own player changed while following: say the speaker's state again right after. */
    private val ownPlayerListener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            if (followed != null) main.post { if (followed != null) tellFollowState() }
        }
    }

    init {
        sonos.onFollowChanged = { tellFollowState() }
        wrapped.addListener(ownPlayerListener)
    }

    /** Tells the session what the followed speaker plays now, or, when following ended, what the phone plays again. */
    private fun tellFollowState() {
        val following = followed != null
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

    override fun getMediaMetadata(): MediaMetadata = followed?.let(::followedMetadata) ?: super.getMediaMetadata()

    override fun isPlaying(): Boolean = followed?.let { it.now.state == SpeakerNow.State.Playing } ?: super.isPlaying()

    override fun getPlayWhenReady(): Boolean = followed?.let { it.now.state == SpeakerNow.State.Playing } ?: super.getPlayWhenReady()

    override fun getPlaybackState(): Int = if (followed != null) Player.STATE_READY else super.getPlaybackState()

    override fun getPlaybackSuppressionReason(): Int =
        if (followed != null) Player.PLAYBACK_SUPPRESSION_REASON_NONE else super.getPlaybackSuppressionReason()

    override fun isLoading(): Boolean = if (followed != null) false else super.isLoading()

    override fun getCurrentPosition(): Long = followed?.positionAt(SystemClock.elapsedRealtime()) ?: super.getCurrentPosition()

    override fun getContentPosition(): Long = followed?.positionAt(SystemClock.elapsedRealtime()) ?: super.getContentPosition()

    override fun getBufferedPosition(): Long = followed?.let { f -> f.now.durationMs.takeIf { it > 0 } ?: f.positionAt(SystemClock.elapsedRealtime()) }
        ?: super.getBufferedPosition()

    override fun getContentBufferedPosition(): Long = followed?.let { bufferedPosition } ?: super.getContentBufferedPosition()

    override fun getDuration(): Long = followed?.let { f -> f.now.durationMs.takeIf { it > 0 } ?: C.TIME_UNSET } ?: super.getDuration()

    override fun getContentDuration(): Long = followed?.let { duration } ?: super.getContentDuration()

    override fun play() = if (sonos.isFollowingSpeaker) sonos.followSetPlaying(true) else super.play()

    override fun pause() = if (sonos.isFollowingSpeaker) sonos.followSetPlaying(false) else super.pause()

    override fun setPlayWhenReady(playWhenReady: Boolean) =
        if (sonos.isFollowingSpeaker) sonos.followSetPlaying(playWhenReady) else super.setPlayWhenReady(playWhenReady)

    override fun seekTo(positionMs: Long) = if (sonos.isFollowingSpeaker) sonos.followSeek(positionMs) else super.seekTo(positionMs)

    override fun seekTo(mediaItemIndex: Int, positionMs: Long) {
        if (sonos.isFollowingSpeaker && mediaItemIndex == super.getCurrentMediaItemIndex()) return sonos.followSeek(positionMs)
        ownMusic()
        super.seekTo(mediaItemIndex, positionMs)
    }

    override fun seekToDefaultPosition(mediaItemIndex: Int) {
        ownMusic()
        super.seekToDefaultPosition(mediaItemIndex)
    }

    override fun seekToNext() = if (sonos.isFollowingSpeaker) sonos.followSkip(next = true) else super.seekToNext()

    override fun seekToNextMediaItem() = if (sonos.isFollowingSpeaker) sonos.followSkip(next = true) else super.seekToNextMediaItem()

    override fun seekToPrevious() = if (sonos.isFollowingSpeaker) sonos.followSkip(next = false) else super.seekToPrevious()

    override fun seekToPreviousMediaItem() =
        if (sonos.isFollowingSpeaker) sonos.followSkip(next = false) else super.seekToPreviousMediaItem()

    override fun setMediaItem(mediaItem: MediaItem) { ownMusic(); super.setMediaItem(mediaItem) }

    override fun setMediaItem(mediaItem: MediaItem, resetPosition: Boolean) { ownMusic(); super.setMediaItem(mediaItem, resetPosition) }

    override fun setMediaItem(mediaItem: MediaItem, startPositionMs: Long) { ownMusic(); super.setMediaItem(mediaItem, startPositionMs) }

    override fun setMediaItems(mediaItems: MutableList<MediaItem>) { ownMusic(); super.setMediaItems(mediaItems) }

    override fun setMediaItems(mediaItems: MutableList<MediaItem>, resetPosition: Boolean) {
        ownMusic(); super.setMediaItems(mediaItems, resetPosition)
    }

    override fun setMediaItems(mediaItems: MutableList<MediaItem>, startIndex: Int, startPositionMs: Long) {
        ownMusic(); super.setMediaItems(mediaItems, startIndex, startPositionMs)
    }

    /** A song of the user's own while following: it plays on that speaker, so the phone stops following first. */
    private fun ownMusic() {
        if (sonos.isFollowingSpeaker) sonos.playOwnMusicOnFollowed()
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
