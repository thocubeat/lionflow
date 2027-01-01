package no.lionflow.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import no.lionflow.app.data.AppSettings
import no.lionflow.app.data.HomeLayout
import no.lionflow.app.door.Door
import no.lionflow.app.door.DoorException
import no.lionflow.app.door.DoorCall
import no.lionflow.app.door.DoorSlot
import no.lionflow.app.door.DoorState
import no.lionflow.app.door.GarageDoor
import no.lionflow.app.ui.AppViewModel
import no.lionflow.app.ui.components.LfCard
import no.lionflow.app.ui.components.LfIcon
import no.lionflow.app.ui.components.LfIcons
import no.lionflow.app.ui.components.PrimaryButton
import no.lionflow.app.ui.components.SecondaryButton
import no.lionflow.app.ui.components.ToggleRow
import no.lionflow.app.ui.l10n.Text
import no.lionflow.app.ui.l10n.tr
import no.lionflow.app.ui.theme.LocalLf
import no.lionflow.app.ui.theme.Type

/** The line in Settings: what is set up, and the way into setting it up. */
fun garageSummary(door: DoorSlot = GarageDoor): String {
    val c = door.config.value ?: return tr("Not set up · phone call, ismartgate, Home Assistant and more")
    return GarageDoor.kindName(c.kind) + (c.doorName.takeIf { it.isNotBlank() && c.kind != "links" }?.let { " · $it" } ?: "")
}

/** The openers as they are offered: a symbol and a few words on what each is for. */
private val OPENERS = listOf(
    Triple("phone", LfIcons.Phone, "Openers with a SIM card, which you ring to open"),
    Triple("ismartgate", LfIcons.Garage, "Works from anywhere"),
    Triple("gogogate2", LfIcons.Garage, "Works on your home Wi-Fi"),
    Triple("homeassistant", LfIcons.Home, "Doors and gates you have there"),
    Triple("links", LfIcons.Globe, "IFTTT, Homey, Shelly and others"),
)

/**
 * Setting up the garage door ([door]: the first or the second), in two steps: how it opens, then only the fields for
 * that, and one button at the bottom that goes on ("Connect", then "Save"). A door that is set up opens on the second.
 * The button in Android Auto and the card on Home are shared by both doors.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun GarageSetup(vm: AppViewModel, s: AppSettings, door: DoorSlot = GarageDoor, onClose: () -> Unit) {
    val c = LocalLf.current
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    val first = door === GarageDoor
    val saved = door.config.collectAsState().value
    val savedSecrets = remember(door) { door.secrets() }
    var name by remember { mutableStateOf(saved?.name.orEmpty()) }
    /** The opener chosen; null while choosing. */
    var kind by remember { mutableStateOf(saved?.kind) }
    var host by remember { mutableStateOf(saved?.host.orEmpty()) }
    var user by remember { mutableStateOf(saved?.user.orEmpty()) }
    var secret by remember { mutableStateOf(savedSecrets.secret) }
    var openUrl by remember { mutableStateOf(savedSecrets.openUrl) }
    var closeUrl by remember { mutableStateOf(savedSecrets.closeUrl) }
    var doors by remember { mutableStateOf<List<Door>?>(saved?.let { listOf(Door(it.door, it.doorName, DoorState.UNKNOWN)) }) }
    var picked by remember { mutableStateOf(saved?.door) }
    var connecting by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var carButton by remember { mutableStateOf("garage" !in HomeLayout.hidden(s.carButtonHidden)) }
    // The card and the button are shared by both doors: what they are now counts once either door is set up, and a first door gets both.
    var homeCard by remember { mutableStateOf(!GarageDoor.anyConfigured || "garage" !in HomeLayout.hidden(s.homeHidden)) }
    var confirmRemove by remember { mutableStateOf(false) }
    // Anything changed in the login means connecting again.
    fun edited() { doors = null; picked = null; error = null }
    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedTextColor = c.text, unfocusedTextColor = c.text, focusedBorderColor = c.accentInk, unfocusedBorderColor = c.line2,
        focusedLabelColor = c.accentInk, unfocusedLabelColor = c.muted, cursorColor = c.accentInk,
    )
    fun config() = GarageDoor.Config(kind ?: "links", host.trim(), user.trim(), picked ?: "1", doors?.firstOrNull { it.id == picked }?.name.orEmpty(), name.trim())
    fun secrets() = GarageDoor.Secrets(secret, openUrl, closeUrl)
    val filled = when (kind) {
        "ismartgate", "gogogate2" -> host.isNotBlank() && user.isNotBlank() && secret.isNotEmpty()
        "homeassistant" -> host.isNotBlank() && secret.isNotBlank()
        "phone" -> secret.isNotBlank()
        else -> openUrl.isNotBlank() && closeUrl.isNotBlank()
    }
    // A number or two links have nothing to sign in to: they are checked as they are saved.
    val plain = kind == "phone" || kind == "links"

    fun store() {
        door.save(config(), secrets())
        vm.settings.update {
            it.copy(homeHidden = HomeLayout.toggle(it.homeHidden, "garage", homeCard), carButtonHidden = HomeLayout.toggle(it.carButtonHidden, "garage", carButton))
        }
        onClose()
    }
    // Saved whether calling was allowed or not: without it, the phone's dialler opens with the number.
    val askCall = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { store() }

    fun goOn() {
        if (connecting || !filled) return
        if (doors != null && !plain) { store(); return }
        connecting = true; error = null
        scope.launch {
            try {
                val found = GarageDoor.serviceFor(config(), secrets()).doors()
                if (found.isEmpty()) error = tr("No doors are set up on the opener")
                else {
                    doors = found; picked = found.first().id
                    if (plain) { if (kind == "phone" && !DoorCall.allowed(ctx)) askCall.launch(android.Manifest.permission.CALL_PHONE) else store() }
                }
            } catch (e: DoorException) { error = tr(e.message.orEmpty()) }
            catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) { error = e.message ?: e.javaClass.simpleName }
            connecting = false
        }
    }

    androidx.compose.material3.ModalBottomSheet(
        onDismissRequest = onClose, containerColor = c.card,
        sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).navigationBarsPadding().imePadding()) {
            val k = kind
            androidx.compose.material3.Text(if (k == null) tr(if (first) "Add a garage door" else "Add a second door or gate") else name.ifBlank { tr(door.defaultName) }, style = Type.stat, color = c.text)
            Spacer(Modifier.height(14.dp))
            if (k == null) {
                Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("How does it open?", style = Type.small, color = c.muted)
                    for ((id, icon, about) in OPENERS) OpenerRow(icon, GarageDoor.kindName(id), about, null) { kind = id; edited() }
                }
                return@Column
            }
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OPENERS.firstOrNull { it.first == k }?.let { (id, icon, about) -> OpenerRow(icon, GarageDoor.kindName(id), about, "Change") { kind = null; edited() } }
                when (k) {
                    "phone" -> OutlinedTextField(secret, { secret = it; edited() }, singleLine = true, colors = fieldColors, modifier = Modifier.fillMaxWidth(),
                        label = { Text("The door's phone number") }, placeholder = { androidx.compose.material3.Text("+47 …") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone))
                    "ismartgate", "gogogate2" -> {
                        OutlinedTextField(host, { host = it; edited() }, singleLine = true, colors = fieldColors, modifier = Modifier.fillMaxWidth(),
                            label = { Text(if (k == "ismartgate") "UDI or IP address" else "IP address") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false))
                        OutlinedTextField(user, { user = it; edited() }, singleLine = true, colors = fieldColors, modifier = Modifier.fillMaxWidth(),
                            label = { Text("Username") }, keyboardOptions = KeyboardOptions(autoCorrectEnabled = false))
                        OutlinedTextField(secret, { secret = it; edited() }, singleLine = true, colors = fieldColors, modifier = Modifier.fillMaxWidth(),
                            label = { Text("Password") }, visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false))
                    }
                    "homeassistant" -> {
                        OutlinedTextField(host, { host = it; edited() }, singleLine = true, colors = fieldColors, modifier = Modifier.fillMaxWidth(),
                            label = { Text("Home Assistant address") }, placeholder = { androidx.compose.material3.Text("https://…") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false))
                        OutlinedTextField(secret, { secret = it.trim(); edited() }, singleLine = true, colors = fieldColors, modifier = Modifier.fillMaxWidth(),
                            label = { Text("Access token") }, visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false))
                    }
                    else -> {
                        OutlinedTextField(openUrl, { openUrl = it; edited() }, singleLine = true, colors = fieldColors, modifier = Modifier.fillMaxWidth(),
                            label = { Text("Link to open") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false))
                        OutlinedTextField(closeUrl, { closeUrl = it; edited() }, singleLine = true, colors = fieldColors, modifier = Modifier.fillMaxWidth(),
                            label = { Text("Link to close") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false))
                    }
                }
                Text(
                    when (k) {
                        "phone" -> "LionFlow rings the number, and the door opens or closes when it knows yours. Allow phone calls when Android asks, so that it also works from Android Auto and the watch."
                        "ismartgate" -> "Use the same username and password as in the ismartgate app. The UDI is in the ismartgate app under Settings → Device; with it the door works from anywhere. The IP address only works on your home Wi-Fi."
                        "gogogate2" -> "Use the same username and password as in the Gogogate app. Works on the same Wi-Fi as the opener."
                        "homeassistant" -> "Make a token in Home Assistant: your profile → Security → Long-lived access tokens. Use the address you reach Home Assistant at from outside to open the door away from home."
                        else -> "LionFlow calls the first link to open and the second to close. Works with IFTTT, Homey, Shelly and most other services that have web links."
                    },
                    style = Type.tiny, color = c.muted,
                )

                doors?.takeIf { !plain }?.let { list ->
                    if (list.size > 1) {
                        Text("Which door?", style = Type.label, color = c.text)
                        list.forEach { d ->
                            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable(role = Role.RadioButton) { picked = d.id }.padding(vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.size(20.dp).clip(CircleShape).background(if (d.id == picked) c.accent else c.line2), contentAlignment = Alignment.Center) {
                                    if (d.id == picked) Box(Modifier.size(8.dp).clip(CircleShape).background(c.onAccent))
                                }
                                Spacer(Modifier.width(10.dp))
                                androidx.compose.material3.Text(d.name, style = Type.body, color = c.text, modifier = Modifier.weight(1f))
                                GarageDoor.label(d.state).takeIf { it.isNotEmpty() }?.let { Text(it, style = Type.tiny, color = c.muted) }
                            }
                        }
                    } else Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        LfIcon(LfIcons.Check, c.accentInk, 18.dp)
                        androidx.compose.material3.Text(tr("Connected") + (list.firstOrNull()?.name?.takeIf { it.isNotBlank() }?.let { " · $it" } ?: ""),
                            style = Type.label, color = c.accentInk)
                    }
                }
                if (plain || doors != null) {
                    OutlinedTextField(name, { name = it }, singleLine = true, colors = fieldColors, modifier = Modifier.fillMaxWidth(),
                        label = { Text("Name") }, placeholder = { androidx.compose.material3.Text(tr(door.defaultName)) })
                    Column(Modifier.clip(RoundedCornerShape(16.dp)).background(c.raised)) {
                        ToggleRow("Button in Android Auto", null, carButton) { carButton = it }
                        ToggleRow("Card on Home", null, homeCard, showDivider = false) { homeCard = it }
                    }
                }
                if (saved != null) Text(if (first) "Remove the garage door" else "Remove the second door", style = Type.small.copy(fontWeight = FontWeight.SemiBold), color = c.danger,
                    modifier = Modifier.clickable { confirmRemove = true }.padding(vertical = 8.dp))
            }
            error?.let { Text(it, style = Type.small, color = c.danger, modifier = Modifier.padding(top = 10.dp)) }
            PrimaryButton(if (connecting) "Connecting…" else if (plain || doors != null) "Save" else "Connect", Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 16.dp), enabled = filled && !connecting) { goOn() }
        }
    }
    if (confirmRemove) AlertDialog(
        onDismissRequest = { confirmRemove = false }, containerColor = c.card,
        title = { Text(if (first) "Remove the garage door?" else "Remove the second door?", color = c.text) },
        text = {
            Text(if (first && !GarageDoor.second.configured) "The login is deleted from the phone. The button in Android Auto and the card on Home go away." else "The login is deleted from the phone.",
                style = Type.small, color = c.muted)
        },
        confirmButton = { TextButton(onClick = { door.remove(); confirmRemove = false; onClose() }) { Text("Remove", color = c.danger) } },
        dismissButton = { TextButton(onClick = { confirmRemove = false }) { Text("Cancel", color = c.muted) } },
    )
}

/** One opener to choose; with [end], the one that is chosen and the word for choosing another. */
@Composable
private fun OpenerRow(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, about: String, end: String?, onClick: () -> Unit) {
    val c = LocalLf.current
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(c.raised).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(if (end != null) c.accent else c.card), contentAlignment = Alignment.Center) {
            LfIcon(icon, if (end != null) c.onAccent else c.accentInk, 20.dp)
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = Type.label, color = c.text)
            Text(about, style = Type.tiny, color = c.muted)
        }
        if (end != null) Text(end, style = Type.small, color = c.accentInk) else LfIcon(LfIcons.Chevron, c.muted, 18.dp)
    }
}

/** A card on Home for each door that is set up. */
@Composable
fun GarageCards(vm: AppViewModel) {
    GarageCard(vm, GarageDoor)
    GarageCard(vm, GarageDoor.second)
}

/** The card on Home: where the door stands, and a button that asks whether to open or close it. */
@Composable
fun GarageCard(vm: AppViewModel, door: DoorSlot = GarageDoor) {
    val c = LocalLf.current
    val cfg = door.config.collectAsState().value ?: return
    val state by door.state.collectAsState()
    val busy by door.busy.collectAsState()
    var ask by remember { mutableStateOf(false) }
    // Fresh state while the card is on show.
    LaunchedEffect(cfg) { while (true) { door.refresh(); delay(30_000L) } }
    val moving = state == DoorState.OPENING || state == DoorState.CLOSING
    LfCard(radius = 24.dp, padding = PaddingValues(18.dp), onClick = { ask = true }) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(if (state == DoorState.OPEN || moving) c.accent else c.raised), contentAlignment = Alignment.Center) {
                LfIcon(LfIcons.Garage, if (state == DoorState.OPEN || moving) c.onAccent else c.text, 24.dp)
            }
            Column(Modifier.weight(1f)) {
                androidx.compose.material3.Text(door.title(), style = Type.stat.copy(fontSize = 20.sp), color = c.text)
                Text(GarageDoor.label(state).ifEmpty { GarageDoor.kindName(cfg.kind) }, style = Type.small, color = if (state == DoorState.OPEN) c.orangeInk else c.muted)
            }
            PrimaryButton(if (busy) "…" else if (door.rung) "Call" else "Open / close", enabled = !busy) { ask = true }
        }
    }
    if (ask) GarageAsk(state, door.oneButton, door.title(), door.rung, onClose = { ask = false }) { open ->
        ask = false
        if (open == null) door.toggleThen { vm.toastText(it) } else door.sendThen(open) { vm.toastText(it) }
    }
}

/**
 * Open, close or cancel: asked before anything moves. With [oneButton] (ismartgate, Gogogate 2) there is one
 * "Open / close" button, like the opener's remote, and with [rung] one that calls the door; [onChoice] then gets null.
 */
@Composable
fun GarageAsk(state: DoorState, oneButton: Boolean, title: String = tr("Garage door"), rung: Boolean = false, onClose: () -> Unit, onChoice: (Boolean?) -> Unit) {
    val c = LocalLf.current
    AlertDialog(
        onDismissRequest = onClose, containerColor = c.card,
        icon = { LfIcon(LfIcons.Garage, c.text, 28.dp) },
        title = { androidx.compose.material3.Text(title, color = c.text) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(if (rung) "Call the garage door? It opens or closes by itself." else when (state) {
                    DoorState.OPEN -> "The door is open. What do you want to do?"
                    DoorState.CLOSED -> "The door is closed. What do you want to do?"
                    else -> "Do you want to open or close the garage door?"
                }, style = Type.small, color = c.muted)
                if (oneButton) PrimaryButton(if (rung) "Call" else "Open / close", Modifier.fillMaxWidth()) { onChoice(null) }
                else Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (state == DoorState.OPEN) {
                        PrimaryButton("Close", Modifier.weight(1f)) { onChoice(false) }
                        SecondaryButton("Open", Modifier.weight(1f)) { onChoice(true) }
                    } else {
                        PrimaryButton("Open", Modifier.weight(1f)) { onChoice(true) }
                        SecondaryButton("Close", Modifier.weight(1f)) { onChoice(false) }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onClose) { Text("Cancel", color = c.muted) } },
    )
}
