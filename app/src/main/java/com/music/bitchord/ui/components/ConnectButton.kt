package com.music.bitchord.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Speaker
import androidx.compose.material.icons.rounded.SpeakerGroup
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.music.bitchord.R
import com.music.bitchord.connect.ConnectLook
import com.music.bitchord.connect.DialConnect
import com.music.bitchord.ui.haptics.Haptic
import com.music.bitchord.ui.haptics.rememberHaptics

/**
 * The speaker icon of Dial Connect, left of the play button in the mini
 * player. Nothing is drawn while the feature is off or no device is trusted.
 * Grey and weak: nothing found. Grey: a device found. Grey with a spinner:
 * connecting. [accent]: this device controls another one.
 *
 * It reads its own state, so no caller passes anything but the colour.
 * A tap does what the rules of plan 6.1 say; a long press opens the chooser.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ConnectButton(
    accent: Color,
    modifier: Modifier = Modifier,
    /** False for the stand-in on the player's panel, which only shows the icon. */
    interactive: Boolean = true,
) {
    val ui by DialConnect.ui.collectAsStateWithLifecycle()
    val visible = ui.look != ConnectLook.HIDDEN
    // The last look that showed, kept while the icon fades out, so it leaves without a jump.
    var lastLook by remember { mutableStateOf(ConnectLook.IDLE) }
    if (visible) lastLook = ui.look
    val look = lastLook
    val haptics = rememberHaptics()
    val base = MaterialTheme.colorScheme.onBackground
    val tint = when (look) {
        ConnectLook.ATTACHED -> accent
        ConnectLook.IDLE, ConnectLook.CONNECTING -> base.copy(alpha = 0.6f)
        else -> base.copy(alpha = 0.3f)
    }
    val description = if (look == ConnectLook.ATTACHED) {
        stringResource(R.string.connect_cd_on, ui.attachedName.orEmpty())
    } else {
        stringResource(R.string.connect_cd_off)
    }
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn() + expandHorizontally(),
        exit = fadeOut() + shrinkHorizontally(),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = modifier
                .size(40.dp)
                .clip(CircleShape)
                .then(
                    if (!interactive) {
                        Modifier
                    } else {
                        Modifier.combinedClickable(
                            role = androidx.compose.ui.semantics.Role.Button,
                            onClick = {
                                haptics.play(Haptic.Select)
                                DialConnect.onButtonTap()
                            },
                            onLongClick = {
                                haptics.play(Haptic.Select)
                                DialConnect.showChooser()
                            },
                        )
                    },
                ),
        ) {
            Icon(
                imageVector = if (look == ConnectLook.ATTACHED) Icons.Rounded.SpeakerGroup else Icons.Rounded.Speaker,
                contentDescription = description,
                tint = tint,
                modifier = Modifier.size(22.dp),
            )
            if (look == ConnectLook.CONNECTING) {
                CircularProgressIndicator(
                    color = tint,
                    strokeWidth = 1.5.dp,
                    modifier = Modifier.size(32.dp),
                )
            }
        }
    }
}
