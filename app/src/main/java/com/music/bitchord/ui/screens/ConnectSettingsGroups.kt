package com.music.bitchord.ui.screens

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Speaker
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.music.bitchord.R
import com.music.bitchord.connect.ConnectSettings
import com.music.bitchord.connect.ConnectTrust
import com.music.bitchord.connect.DialConnect
import com.music.bitchord.data.sync.CloudSync
import com.music.bitchord.data.sync.SyncProvider
import com.music.bitchord.ui.components.IosSwitch
import androidx.compose.ui.platform.LocalContext

/**
 * The Dial Connect part of Settings > Cloud Sync and Backup. In its own file:
 * SettingsSheet.kt is very large, and R8 has made VerifyErrors in big composables.
 * Its preferences are device-only (file `dial_connect`), so they never sync.
 */
@Composable
internal fun ConnectSettingsGroups(search: SettingsSearch) {
    val context = LocalContext.current
    val enabled by ConnectSettings.enabled.collectAsStateWithLifecycle()
    val showOthers by ConnectSettings.showOthers.collectAsStateWithLifecycle()
    val provider by CloudSync.provider.collectAsStateWithLifecycle()
    val devices by DialConnect.devices.collectAsStateWithLifecycle()
    val trusted by ConnectTrust.get(context).entries.collectAsStateWithLifecycle()

    SearchableSettingsGroup(search, header = stringResource(R.string.connect_title)) {
        val title = stringResource(R.string.connect_title)
        row(title, "connect", "remote", "control", "other device", "speaker", "wi-fi") {
            SettingsRow(
                icon = Icons.Rounded.Speaker,
                title = title,
                subtitle = stringResource(R.string.connect_subtitle),
                trailing = { IosSwitch(checked = enabled, onCheckedChange = ConnectSettings::setEnabled) },
                onClick = { ConnectSettings.setEnabled(!enabled) },
            )
        }
        val showTitle = stringResource(R.string.connect_show_others)
        row(showTitle, "auto", "attach", "other device") {
            SettingsRow(
                icon = Icons.Rounded.MusicNote,
                title = showTitle,
                subtitle = stringResource(R.string.connect_show_others_subtitle),
                enabled = enabled,
                trailing = { IosSwitch(checked = showOthers, onCheckedChange = ConnectSettings::setShowOthers, enabled = enabled) },
                onClick = { ConnectSettings.setShowOthers(!showOthers) },
            )
        }
    }

    SearchableSettingsGroup(search, header = stringResource(R.string.connect_devices)) {
        if (trusted.isEmpty()) {
            val hint = if (provider == SyncProvider.GOOGLE_DRIVE || provider == SyncProvider.WEBDAV) {
                stringResource(R.string.connect_hint_sync)
            } else {
                stringResource(R.string.connect_hint_provider)
            }
            row(hint, "connect", "devices") {
                SettingsRow(icon = Icons.Rounded.Devices, title = stringResource(R.string.connect_devices), subtitle = hint)
            }
        }
        trusted.forEach { entry ->
            val view = devices.firstOrNull { it.id == entry.id }
            row(entry.name, "connect", "devices") {
                SettingsRow(
                    icon = Icons.Rounded.Devices,
                    title = entry.name,
                    subtitle = when {
                        entry.keyChanged -> stringResource(R.string.connect_key_changed)
                        view?.found == true -> stringResource(R.string.connect_found)
                        else -> stringResource(R.string.connect_not_found)
                    },
                    enabled = enabled,
                    trailing = {
                        IosSwitch(
                            checked = entry.allowed,
                            onCheckedChange = { ConnectTrust.get(context).setAllowed(entry.id, it) },
                            enabled = enabled,
                        )
                    },
                    onClick = {
                        when {
                            entry.keyChanged -> ConnectTrust.get(context).trustAgain(entry.id)
                            view?.connected == true -> DialConnect.attach(entry.id)
                        }
                    },
                )
            }
        }
    }
}
