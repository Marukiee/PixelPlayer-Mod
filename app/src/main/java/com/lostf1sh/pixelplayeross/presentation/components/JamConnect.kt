package com.lostf1sh.pixelplayeross.presentation.components

import androidx.compose.material.icons.rounded.Edit
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lostf1sh.pixelplayeross.R
import com.lostf1sh.pixelplayeross.data.jam.JamAsk
import com.lostf1sh.pixelplayeross.data.jam.JamDevice
import com.lostf1sh.pixelplayeross.data.jam.JamPerson
import com.lostf1sh.pixelplayeross.data.jam.JamUiState
import com.lostf1sh.pixelplayeross.data.jam.jamAppName
import com.lostf1sh.pixelplayeross.presentation.viewmodel.JamViewModel
import kotlinx.coroutines.launch

/** Mod: "Jams nearby" at the top of Connect's Devices tab: a Jam on this Wi-Fi, to join. Nothing while there is none. */
@Composable
internal fun JamNearbySection(state: JamUiState, onJoin: (JamDevice) -> Unit, onCancel: () -> Unit) {
    val jams = state.jamsNearby
    if (jams.isEmpty() || state.inJam) return
    Column(modifier = Modifier.fillMaxWidth()) {
        JamSectionHeader(stringResource(R.string.jam_nearby_title), stringResource(R.string.jam_nearby_hint))
        jams.forEach { jam ->
            val waiting = state.waitingFor == jam.key
            OutputRow(
                title = stringResource(R.string.jam_title, jam.who),
                status = null,
                icon = Icons.Rounded.Groups,
                isSelected = false,
                isBusy = waiting,
                onClick = { if (waiting) onCancel() else onJoin(jam) },
                letter = jam.who.take(1).uppercase(),
                // The title already names the person; the line says which app, or that you wait.
                subtitle = if (waiting) stringResource(R.string.jam_waiting, jam.who) else jamAppName(jam.app),
                modifier = Modifier.padding(bottom = DeviceRowSpacing),
                // 6dp on top of the row's 12dp: as much room right of the button as above it (Mark).
                trailing = if (waiting) null else { _ ->
                    Button(onClick = { onJoin(jam) }, modifier = Modifier.padding(end = 6.dp)) {
                        Text(stringResource(R.string.jam_join))
                    }
                }
            )
        }
    }
}

/**
 * Mod: "Start a Jam" on Controls, under what plays (Mark). While a Jam runs it is the Jam's own row: yours with how
 * many are in it, or the host's while you are a guest; a tap opens the Jam sheet.
 */
@Composable
internal fun JamStartRow(
    state: JamUiState,
    onStart: () -> Unit,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier
) {
    val inJam = state.inJam
    // Grey while a Jam can't start (a takeover, following a speaker); a tap says why (Mark: no lasting warnings).
    val blocked = !inJam && state.startBlocked != null
    OutputRow(
        title = when {
            state.hosting -> stringResource(R.string.jam_yours)
            state.hostName != null -> stringResource(R.string.jam_title, state.hostName)
            else -> stringResource(R.string.jam_start)
        },
        status = null,
        icon = Icons.Rounded.Groups,
        isSelected = inJam,
        isBusy = false,
        onClick = { if (inJam) onOpen() else onStart() },
        subtitle = when {
            // Someone knocking shows here too: the card at the top is under the panel while it is open.
            state.hosting && state.asking.isNotEmpty() -> stringResource(R.string.jam_row_asking, state.asking.first().who)
            state.hosting -> pluralStringResource(R.plurals.jam_people, state.people.size, state.people.size)
            state.hostName != null -> stringResource(R.string.jam_in_guest)
            else -> stringResource(R.string.jam_start_hint)
        },
        tonal = true,
        modifier = modifier.alpha(if (blocked) 0.38f else 1f)
    )
}

/**
 * Mod: the Jam sheet. Who is in it; for the host also inviting people nearby, whether guests may control playback,
 * taking someone out and ending it; for a guest leaving it.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun JamSheet(state: JamUiState, jam: JamViewModel, onDismiss: () -> Unit) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val hosting = state.hosting

    // The back gesture follows the thumb and the sheet slides away, as the connect panel (Mark).
    FollowBackSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = if (hosting) stringResource(R.string.jam_yours) else stringResource(R.string.jam_title, state.hostName.orEmpty()),
                style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
                modifier = Modifier.padding(start = 4.dp)
            )
            Text(
                text = if (hosting) stringResource(R.string.jam_host_hint) else stringResource(R.string.jam_guest_hint, state.hostName.orEmpty()),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 4.dp, bottom = 4.dp)
            )
            // Who knocks, answered here as well: the card at the top is under this sheet while it is open.
            if (hosting && state.asking.isNotEmpty()) {
                JamSheetHeading(stringResource(R.string.jam_wants_title))
                state.asking.forEach { person ->
                    JamPersonRow(name = person.who, sub = "${person.device} · ${jamAppName(person.app)}", highlighted = false) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TextButton(onClick = { jam.refuse(person) }) { Text(stringResource(R.string.jam_no)) }
                            Button(onClick = { jam.letIn(person) }) { Text(stringResource(R.string.jam_let_in)) }
                        }
                    }
                }
            }
            JamSheetHeading(stringResource(R.string.jam_in_this))
            state.people.forEach { person ->
                val isHost = person.gid == JamUiState.HOST_GID
                val sub = when {
                    hosting && isHost -> stringResource(R.string.jam_you_host)
                    isHost -> stringResource(R.string.jam_host)
                    person.gid == state.you -> stringResource(R.string.jam_you)
                    else -> "${person.device} · ${jamAppName(person.app)}"
                }
                val mine = (hosting && isHost) || person.gid == state.you
                JamPersonRow(
                    name = person.who,
                    sub = sub,
                    highlighted = isHost,
                    onRemove = if (hosting && !isHost) ({ jam.remove(person) }) else null,
                    onEdit = if (mine) ({ jam.editName(true) }) else null
                )
            }
            if (hosting && state.guests.isEmpty()) JamNote(stringResource(R.string.jam_nobody))
            if (hosting) {
                JamSheetHeading(stringResource(R.string.jam_invite_title))
                val invitable = state.invitable
                if (invitable.isEmpty()) JamNote(stringResource(R.string.jam_invite_none))
                invitable.forEach { device ->
                    JamPersonRow(name = device.who, sub = "${device.device} · ${jamAppName(device.app)}", highlighted = false) {
                        // Invited stays in the button's place, greyed, so the row does not jump.
                        val invited = device.key in state.invited
                        OutlinedButton(onClick = { jam.invite(device) }, enabled = !invited) {
                            Text(stringResource(if (invited) R.string.jam_invited else R.string.jam_invite))
                        }
                    }
                }
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp)
                        .clip(RoundedCornerShape(24.dp))
                        .clickable { jam.setControl(!state.control) },
                    color = MaterialTheme.colorScheme.surfaceContainerHigh
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(stringResource(R.string.jam_control), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            Text(
                                stringResource(R.string.jam_control_hint),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Switch(checked = state.control, onCheckedChange = { jam.setControl(it) })
                    }
                }
            }
            OutlinedButton(
                onClick = {
                    scope.launch { sheetState.hide() }.invokeOnCompletion {
                        if (hosting) jam.end() else jam.leave()
                        onDismiss()
                    }
                },
                shape = RoundedCornerShape(50),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp)
                    .height(52.dp)
            ) {
                Text(
                    stringResource(if (hosting) R.string.jam_end else R.string.jam_leave),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.error
                )
            }
        }
    }
}

/**
 * Mod: the card at the top that asks something about a Jam, above the app: someone who wants into the Jam you host
 * (name, device and app, as agreed), or an invite to someone else's. One at a time.
 */
@Composable
fun JamAskCard(modifier: Modifier = Modifier) {
    val jam: JamViewModel = hiltViewModel()
    val state by jam.state.collectAsStateWithLifecycle()
    val ask = state.ask
    // Keeps its words while it slides away.
    var shown by remember { mutableStateOf(ask) }
    if (ask != null) shown = ask
    AnimatedVisibility(
        visible = ask != null,
        // The raw status bar height: the app's root has used the insets up already.
        modifier = modifier
            .padding(top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 8.dp, start = 12.dp, end = 12.dp),
        enter = fadeIn() + slideInVertically { -it / 2 },
        exit = fadeOut() + slideOutVertically { -it / 2 }
    ) {
        val current = shown ?: return@AnimatedVisibility
        val (name, title, sub) = when (current) {
            is JamAsk.Join -> Triple(
                current.person.who,
                stringResource(R.string.jam_ask_join, current.person.who),
                "${current.person.device} · ${jamAppName(current.person.app)}"
            )
            is JamAsk.Invite -> Triple(
                current.from.who,
                stringResource(R.string.jam_ask_invite, current.from.who),
                "${current.from.device} · ${jamAppName(current.from.app)}"
            )
        }
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHighest,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(start = 20.dp, end = 16.dp, top = 18.dp, bottom = 12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    JamLetter(name, 44.dp, highlighted = true)
                    Column(modifier = Modifier
                        .padding(start = 14.dp)
                        .weight(1f)) {
                        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 2)
                        Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)
                ) {
                    val isJoin = current is JamAsk.Join
                    TextButton(onClick = { if (isJoin) jam.refuse() else jam.declineInvite() }) {
                        Text(stringResource(if (isJoin) R.string.jam_no else R.string.jam_not_now))
                    }
                    Button(onClick = {
                        when (current) {
                            is JamAsk.Join -> jam.letIn(current.person)
                            is JamAsk.Invite -> jam.acceptInvite()
                        }
                    }) {
                        Text(stringResource(if (isJoin) R.string.jam_let_in else R.string.jam_join))
                    }
                }
            }
        }
    }
}

/** Mod: a person's first letter in a round tonal patch; the host's in the primary colour. */
@Composable
internal fun JamLetter(name: String, size: Dp, highlighted: Boolean, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val container = if (highlighted) colors.primaryContainer else colors.tertiaryContainer
    val content = if (highlighted) colors.onPrimaryContainer else colors.onTertiaryContainer
    Box(
        modifier = modifier
            .size(size)
            .background(container, CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = name.take(1).uppercase(),
            color = content,
            fontWeight = FontWeight.Bold,
            fontSize = (size.value * 0.42f).sp
        )
    }
}

/** Mod: the mark in the queue for a song a guest added: their letter, small. */
@Composable
internal fun JamAddedByMark(name: String, modifier: Modifier = Modifier) {
    val description = stringResource(R.string.jam_added_by_cd, name)
    JamLetter(name, 22.dp, highlighted = false, modifier = modifier.semantics { contentDescription = description })
}

@Composable
private fun JamSectionHeader(title: String, hint: String) {
    Column(
        modifier = Modifier
            .padding(horizontal = 4.dp)
            .padding(top = 4.dp, bottom = DeviceRowSpacing),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(text = title, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold))
        Text(text = hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun JamSheetHeading(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 4.dp, top = 10.dp)
    )
}

@Composable
private fun JamNote(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp)
    )
}

@Composable
private fun JamPersonRow(
    name: String,
    sub: String,
    highlighted: Boolean,
    onRemove: (() -> Unit)? = null,
    /** Mod: your own row: change the name others see. */
    onEdit: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp)),
        color = MaterialTheme.colorScheme.surfaceContainerHigh
    ) {
        // A button at the end keeps as much room to its right as above it (Mark); the X icon has its own padding.
        val endPadding = if (onRemove == null && onEdit == null && trailing != null) 14.dp else 8.dp
        Row(
            modifier = Modifier.padding(start = 14.dp, end = endPadding, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            JamLetter(name, 40.dp, highlighted)
            Column(modifier = Modifier
                .padding(start = 14.dp)
                .weight(1f)) {
                Text(name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            when {
                onRemove != null -> IconButton(onClick = onRemove) {
                    Icon(
                        Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.jam_remove_cd, name),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                onEdit != null -> IconButton(onClick = onEdit) {
                    Icon(
                        Icons.Rounded.Edit,
                        contentDescription = stringResource(R.string.jam_name_edit_cd),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                trailing != null -> trailing()
                else -> Spacer(Modifier.size(48.dp))
            }
        }
    }
}

/**
 * Mod: the name others see in Jams, asked over the whole app: the connect panel goes away when the keyboard comes up,
 * so the question can't live in it. Shown while [JamUiState.editingName].
 */
@Composable
fun JamNameQuestion() {
    val jam: JamViewModel = hiltViewModel()
    val state by jam.state.collectAsStateWithLifecycle()
    if (!state.editingName) return
    JamNameDialog(jam.pickedName, onSave = { jam.setName(it); jam.editName(false) }, onDismiss = { jam.editName(false) })
}

@Composable
private fun JamNameDialog(current: String, onSave: (String) -> Unit, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf(current) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.jam_name_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.jam_name_hint), style = MaterialTheme.typography.bodyMedium)
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it.take(40) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = { TextButton(onClick = { onSave(text.trim()) }) { Text(stringResource(R.string.jam_save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.jam_cancel)) } }
    )
}
