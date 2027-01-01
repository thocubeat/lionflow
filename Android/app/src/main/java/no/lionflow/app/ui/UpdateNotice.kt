package no.lionflow.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import no.lionflow.app.ui.components.LfIcon
import no.lionflow.app.ui.components.LfIcons
import no.lionflow.app.ui.components.softShadow
import no.lionflow.app.ui.l10n.L10n
import no.lionflow.app.ui.l10n.Text
import no.lionflow.app.ui.theme.LocalLf
import no.lionflow.app.ui.theme.Type

const val PLAY_PAGE = "https://play.google.com/store/apps/details?id=no.lionflow.app"

/** A small strip above the menu when a newer version is out. [onRead] opens what is new in it, when there is something to read. */
@Composable
fun UpdateTicker(version: String?, onRead: (() -> Unit)?, onUpdate: () -> Unit, onCancel: () -> Unit) {
    val c = LocalLf.current
    val shape = RoundedCornerShape(20.dp)
    // On a wide screen the menu is at the side, so there is nothing below to stay clear of.
    val wide = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp >= 600
    Box(
        Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.navigationBars).padding(bottom = if (wide) 20.dp else 104.dp, start = 14.dp, end = 14.dp),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Row(
            Modifier.widthIn(max = 460.dp).softShadow(shape, 12.dp).clip(shape).background(c.card).border(1.dp, c.line2, shape).padding(start = 14.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).then(if (onRead != null) Modifier.clickable(role = Role.Button, onClick = onRead) else Modifier).heightIn(min = 44.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                LfIcon(LfIcons.Download, c.accentInk, 20.dp)
                Column {
                    Text("Update available", style = Type.label, color = c.text)
                    if (version != null) Text("LionFlow $version", style = Type.tiny, color = c.muted)
                }
            }
            Box(
                Modifier.padding(start = 10.dp).clip(CircleShape).background(c.accent).clickable(role = Role.Button, onClick = onUpdate).heightIn(min = 40.dp).widthIn(max = 170.dp).padding(horizontal = 16.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) { Text("Update now", style = Type.label, color = c.onAccent, textAlign = TextAlign.Center) }
            Box(
                Modifier.size(44.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onCancel).semantics { contentDescription = L10n.tr("Cancel") },
                contentAlignment = Alignment.Center,
            ) { LfIcon(LfIcons.Close, c.muted, 18.dp) }
        }
    }
}

/** Once, in a copy from GitHub: the app can be had from Google Play now. */
@Composable
fun PlayNote(onOpen: () -> Unit, onClose: () -> Unit) {
    val c = LocalLf.current
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onClose, containerColor = c.card,
        title = { Text("LionFlow is now on Google Play", color = c.text) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("You can now get the public version there. Updates come by themselves, and LionFlow shows up in Android Auto.", style = Type.body, color = c.text)
                Text("Back up first (Settings, Driving data, Back up app data): this copy may have to be uninstalled before Google Play can install its own. A watch app has to come from the same place as the phone app.", style = Type.small, color = c.text2)
            }
        },
        confirmButton = { androidx.compose.material3.TextButton(onClick = onOpen) { Text("Open Google Play", color = c.accentInk) } },
        dismissButton = { androidx.compose.material3.TextButton(onClick = onClose) { Text("Not now", color = c.muted) } },
    )
}
