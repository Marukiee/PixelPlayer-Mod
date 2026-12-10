package com.lostf1sh.pixelplayeross.presentation.viewmodel

import androidx.lifecycle.ViewModel
import com.lostf1sh.pixelplayeross.data.jam.JamController
import com.lostf1sh.pixelplayeross.data.jam.JamDevice
import com.lostf1sh.pixelplayeross.data.jam.JamPerson
import com.lostf1sh.pixelplayeross.data.jam.JamUiState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.StateFlow
import javax.inject.Inject

/** Mod: the Jam for the screens (Connect, the Jam sheet, the card at the top and the queue). */
@HiltViewModel
class JamViewModel @Inject constructor(private val jam: JamController) : ViewModel() {
    val state: StateFlow<JamUiState> = jam.state

    fun start() = jam.start()
    fun end() = jam.end()
    fun join(device: JamDevice) = jam.join(device)
    fun cancelJoin() = jam.cancelJoin()
    fun leave() = jam.leave()
    fun invite(device: JamDevice) = jam.invite(device)
    fun letIn(person: JamPerson) = jam.letIn(person)
    fun refuse() = jam.refuse()
    fun refuse(person: JamPerson) = jam.refuse(person)
    fun acceptInvite() = jam.acceptInvite()
    fun declineInvite() = jam.declineInvite()
    fun remove(person: JamPerson) = jam.remove(person)
    fun setControl(on: Boolean) = jam.setControl(on)
    /** Looks for Jams and apps nearby while Connect or the Jam sheet is open. */
    fun look(on: Boolean) = jam.look(on)

    /** The name shown in Jams, as picked (empty for the device's name). */
    val pickedName: String get() = jam.pickedName
    fun setName(name: String) = jam.setName(name)
    fun editName(open: Boolean) = jam.editName(open)

    // Searching the host's music as a guest.
    val covers: StateFlow<Map<String, android.net.Uri>> = jam.covers
    suspend fun searchHost(q: String): List<com.lostf1sh.pixelplayeross.data.remote.RemoteTrack>? = jam.searchHost(q)
    fun addHostSong(id: String) = jam.addHostSong(id)
}
