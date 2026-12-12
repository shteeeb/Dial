package com.music.bitchord.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.music.bitchord.R
import com.music.bitchord.connect.ConnectDevice
import com.music.bitchord.connect.ConnectRules
import com.music.bitchord.connect.DialConnect

/**
 * Hosts the Dial Connect chooser when the speaker button asks for it. Placed
 * one time near the other hosts, so no caller of the mini player carries it.
 */
@Composable
fun ConnectDialogHost() {
    val open by DialConnect.chooser.collectAsStateWithLifecycle()
    if (!open) return
    GlassAlert(
        title = stringResource(R.string.connect_title),
        onDismiss = { DialConnect.hideChooser() },
    ) {
        ConnectChooserRows(onChosen = { DialConnect.hideChooser() })
    }
}

/**
 * The device chooser: "This Device", then one row for each trusted device
 * that is switched on. Tap a device to control it; tap "This Device" to
 * play here again.
 */
@Composable
fun ColumnScope.ConnectChooserRows(onChosen: () -> Unit) {
    val devices by DialConnect.devices.collectAsStateWithLifecycle()
    val attached by DialConnect.attachedId.collectAsStateWithLifecycle()
    val shown = devices.filter { it.allowed && !it.keyChanged }
    ChooserRow(
        icon = { Icon(Icons.Rounded.PhoneAndroid, null, tint = LocalContentColor.current, modifier = Modifier.size(22.dp)) },
        title = stringResource(R.string.connect_this_device),
        subtitle = null,
        checked = attached == null,
        enabled = true,
        onClick = {
            DialConnect.detachToThisDevice()
            onChosen()
        },
    )
    shown.forEach { device ->
        val status = ConnectRules.deviceStatus(device.found, device.connected, device.playing, device.unreachable)
        val line = when {
            device.outdated -> stringResource(R.string.connect_update_peer, device.name)
            status == ConnectRules.DeviceStatus.PLAYING ->
                stringResource(R.string.connect_playing_line, device.title.orEmpty(), device.artist.orEmpty())
            status == ConnectRules.DeviceStatus.PAUSED -> stringResource(R.string.connect_paused)
            status == ConnectRules.DeviceStatus.CONNECTING -> stringResource(R.string.connect_connecting)
            status == ConnectRules.DeviceStatus.UNREACHABLE -> stringResource(R.string.connect_unreachable)
            else -> stringResource(R.string.connect_not_found)
        }
        ChooserRow(
            icon = { Icon(Icons.Rounded.Devices, null, tint = LocalContentColor.current, modifier = Modifier.size(22.dp)) },
            title = device.name,
            subtitle = line,
            checked = attached == device.id,
            enabled = device.connected && !device.outdated,
            onClick = {
                if (DialConnect.attach(device.id)) onChosen()
            },
        )
    }
    if (shown.none { it.found }) {
        Text(
            text = stringResource(R.string.connect_searching),
            style = MaterialTheme.typography.bodyMedium,
            color = LocalContentColor.current.copy(alpha = 0.6f),
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp, start = 4.dp),
        )
    }
}

@Composable
private fun ChooserRow(
    icon: @Composable () -> Unit,
    title: String,
    subtitle: String?,
    checked: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .alpha(if (enabled) 1f else 0.45f)
            .heightIn(min = 52.dp)
            .padding(horizontal = 6.dp, vertical = 8.dp),
    ) {
        icon()
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle != null) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = LocalContentColor.current.copy(alpha = 0.65f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (checked) {
            Icon(Icons.Rounded.Check, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp))
        } else {
            Spacer(Modifier.width(22.dp))
        }
    }
}
