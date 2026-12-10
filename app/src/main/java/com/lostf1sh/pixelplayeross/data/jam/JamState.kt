package com.lostf1sh.pixelplayeross.data.jam

/**
 * Mod: the Jam with SpotCopy (Android and Mac): friends on the same Wi-Fi add songs to the queue of whoever plays.
 * The protocol is agreed with the SpotCopy sessions (SPOTCOPY-JAM-VOORSTEL.md): its own service and port, never the
 * remote player's line.
 */

/** Someone in a Jam, with the id the host gave out; gid [HOST_GID] is the host. */
data class JamPerson(val gid: String, val who: String, val device: String, val app: String)

/** A device with SpotCopy or PixelPlayer open on this Wi-Fi; [jam] is set while it hosts a Jam. */
data class JamDevice(
    val key: String,
    val who: String,
    val device: String,
    val app: String,
    val jam: String? = null,
    /** "host:port" of its Jam listener (an IPv6 address in brackets). */
    val address: String = ""
)

/** The one card at a time that asks something: someone who wants into the Jam you host, or an invite to another one. */
sealed interface JamAsk {
    data class Join(val person: JamPerson) : JamAsk
    data class Invite(val from: JamDevice) : JamAsk
}

data class JamUiState(
    /** This phone hosts a Jam. */
    val hosting: Boolean = false,
    /** The host's name while this phone is a guest in someone else's Jam. */
    val hostName: String? = null,
    /** The name this phone shows in a Jam: a name you pick, or the device's; never the Navidrome user. */
    val me: String = "",
    /** Everyone in the Jam, the host first. */
    val people: List<JamPerson> = emptyList(),
    /** This phone's gid as a guest. */
    val you: String? = null,
    /** Devices with SpotCopy or PixelPlayer open on this Wi-Fi. */
    val nearby: List<JamDevice> = emptyList(),
    /** Keys of the devices invited just now. */
    val invited: Set<String> = emptySet(),
    /** The key of the Jam this phone asked to join, while its host has not let it in yet. */
    val waitingFor: String? = null,
    /** Guests may play, pause, skip and take out any song. Off unless the host turns it on. */
    val control: Boolean = false,
    val ask: JamAsk? = null,
    /** People asking to come into the Jam you host, oldest first. */
    val asking: List<JamPerson> = emptyList(),
    /** The question for your name in Jams is open. */
    val editingName: Boolean = false,
    /** Start a Jam is grey for this reason (a takeover, following a speaker); null when it can start. */
    val startBlocked: String? = null
) {
    val inJam: Boolean get() = hosting || hostName != null
    val guests: List<JamPerson> get() = people.filter { it.gid != HOST_GID }
    val jamsNearby: List<JamDevice> get() = nearby.filter { it.jam != null }
    val invitable: List<JamDevice> get() = nearby.filter { it.jam == null }

    companion object {
        const val HOST_GID = "h"
    }
}

/** The app's name as people know it, from the `app` field. */
fun jamAppName(app: String): String = when {
    app.startsWith("spotcopy-mac") -> "SpotCopy for Mac"
    app.startsWith("spotcopy") -> "SpotCopy"
    app.startsWith("pixelplayer") -> "PixelPlayer"
    else -> app
}
