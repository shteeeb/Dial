package com.music.bitchord.ui.theme

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AlertDialogDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/**
 * Material's alert with the app's text scale in it. An alert is a window of its
 * own, so each of its parts needs [WithTextScale] again.
 */
@Composable
fun ScaledAlertDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    dismissButton: (@Composable () -> Unit)? = null,
    title: (@Composable () -> Unit)? = null,
    text: (@Composable () -> Unit)? = null,
    containerColor: Color = AlertDialogDefaults.containerColor,
) {
    fun scaled(part: (@Composable () -> Unit)?): (@Composable () -> Unit)? =
        part?.let { { WithTextScale(it) } }
    AlertDialog(
        onDismissRequest = onDismissRequest,
        confirmButton = { WithTextScale(confirmButton) },
        dismissButton = scaled(dismissButton),
        title = scaled(title),
        text = scaled(text),
        containerColor = containerColor,
    )
}
