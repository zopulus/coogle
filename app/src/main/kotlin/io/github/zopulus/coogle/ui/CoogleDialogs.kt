// Material component conventions follow tiann/KernelSU (GPL-3.0); see NOTICE.txt.
package io.github.zopulus.coogle.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.suqi8.coui.kmp.layout.DialogButtonBar
import io.github.suqi8.coui.kmp.layout.DialogButtonBarAction
import io.github.suqi8.coui.kmp.layout.DialogDefaults
import io.github.suqi8.coui.kmp.overlay.OverlayLoadingDialog
import io.github.zopulus.coogle.FeaturePolicy
import io.github.zopulus.coogle.R

private data class DialogTexts(
    val title: String,
    val message: String?,
    val confirm: String,
    val confirmEnabled: Boolean,
    val dismiss: String?,
)

@Composable
private fun resolveDialogTexts(state: CoogleState): DialogTexts {
    val title = when (state.dialog) {
        DialogKind.HEY_GOOGLE_INFO -> "Hey Google"
        else -> stringResource(when (state.dialog) {
            DialogKind.COMPANION -> state.companionDialogTitleRes
            DialogKind.COMPANION_INFO -> R.string.pref_companion_title
            DialogKind.LIVE_CAPTION_INFO -> R.string.pref_live_caption_title
            DialogKind.PRIVACY_LOCATION_INFO -> R.string.pref_privacy_location_title
            DialogKind.PRIVACY_NETWORK_INFO -> R.string.pref_privacy_network_title
            DialogKind.PRIVACY_PHONE_INFO -> R.string.pref_privacy_phone_title
            DialogKind.RESTART -> R.string.dialog_restart_title
            DialogKind.INSTALLED -> R.string.dialog_installed_title
            DialogKind.HIDE_ICON -> R.string.dialog_hide_icon_title
            DialogKind.ROOT_REQUIRED -> R.string.dialog_root_required_title
            else -> R.string.dialog_failed_title
        })
    }
    val message = when (state.dialog) {
        DialogKind.COMPANION -> when {
            state.companionChecking || state.companionError.isNotEmpty() ||
                state.companion == CompanionState.MISMATCH || state.companion == CompanionState.UNVERIFIED ||
                    state.companion == CompanionState.AUDIO_WARNING ->
                companionSummaryText(state)
            else -> state.detectorSummary?.let { stringResource(it) }
        }
        DialogKind.COMPANION_INFO -> stringResource(R.string.info_companion_message)
        DialogKind.HEY_GOOGLE_INFO -> stringResource(R.string.info_hey_google_message)
        DialogKind.LIVE_CAPTION_INFO -> stringResource(R.string.info_live_caption_message)
        DialogKind.PRIVACY_LOCATION_INFO -> stringResource(R.string.info_privacy_location_message)
        DialogKind.PRIVACY_NETWORK_INFO -> stringResource(R.string.info_privacy_network_message)
        DialogKind.PRIVACY_PHONE_INFO -> stringResource(R.string.info_privacy_phone_message)
        DialogKind.RESTART -> if (state.restartTargets.isEmpty()) stringResource(R.string.dialog_restart_message)
            else stringResource(R.string.dialog_restart_selected, formatScopeList(state.restartTargets))
        DialogKind.INSTALLED -> stringResource(if (state.companion == CompanionState.DISABLED)
            R.string.dialog_installed_disabled
            else if (state.features[FeaturePolicy.HEY_GOOGLE] == true)
            R.string.dialog_installed_hey_google
            else R.string.dialog_installed_default)
        DialogKind.HIDE_ICON -> stringResource(R.string.dialog_hide_icon_message)
        else -> state.dialogText
    }
    val confirm = stringResource(when (state.dialog) {
        DialogKind.COMPANION -> state.companionConfirmRes
        DialogKind.RESTART -> R.string.dialog_confirm_restart_scopes
        DialogKind.HIDE_ICON -> R.string.dialog_confirm_hide
        else -> R.string.dialog_confirm_ok
    })
    val confirmEnabled = when (state.dialog) {
        DialogKind.RESTART -> state.canRestartScopes
        DialogKind.COMPANION -> state.canInteract && !state.companionChecking
        else -> !state.busy && !state.restarting
    }
    val dismiss = when (state.dialog) {
        DialogKind.COMPANION, DialogKind.RESTART, DialogKind.HIDE_ICON -> stringResource(R.string.dialog_dismiss_cancel)
        else -> null
    }
    return DialogTexts(title, message, confirm, confirmEnabled, dismiss)
}

@Composable
internal fun CouiCoogleDialog(
    current: CoogleState,
    backdrop: io.github.suqi8.coui.kmp.blur.LayerBackdrop?,
    onClosingChange: (Boolean) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val dialogTexts = if (current.dialog != DialogKind.NONE) resolveDialogTexts(current) else null
    CouiRetainedDialog(
        data = dialogTexts,
        backdrop = backdrop,
        title = { it.title },
        summary = { it.message },
        onClosingChange = onClosingChange,
        onDismissRequest = onDismiss,
    ) { texts, visible ->
        if (texts.message == null) Spacer(Modifier.height(12.dp))
        DialogButtonBar(
            negative = texts.dismiss?.let { DialogButtonBarAction(it, onClick = { if (visible) onDismiss() }) },
            positive = DialogButtonBarAction(texts.confirm, enabled = texts.confirmEnabled, onClick = { if (visible) onConfirm() }),
        )
    }
}

@Composable
internal fun MaterialCoogleDialog(current: CoogleState, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    if (current.dialog == DialogKind.NONE) return
    val texts = resolveDialogTexts(current)
    val icon = when (current.dialog) {
        DialogKind.COMPANION, DialogKind.COMPANION_INFO, DialogKind.INSTALLED -> ControlIcons.OutlinedExtension
        DialogKind.HEY_GOOGLE_INFO -> ControlIcons.Mic
        DialogKind.LIVE_CAPTION_INFO -> ControlIcons.ClosedCaption
        DialogKind.PRIVACY_LOCATION_INFO -> ControlIcons.LocationOff
        DialogKind.PRIVACY_NETWORK_INFO -> ControlIcons.WifiOff
        DialogKind.PRIVACY_PHONE_INFO -> ControlIcons.PhoneDisabled
        DialogKind.RESTART -> ControlIcons.Restart
        DialogKind.HIDE_ICON -> ControlIcons.VisibilityOff
        else -> ControlIcons.Info
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = MaterialTheme.shapes.extraLarge,
        icon = {
            if (current.dialog == DialogKind.RESTART) MaterialControlIcon(icon) else Icon(icon, null)
        },
        title = { Text(texts.title) },
        text = texts.message?.let { message ->
            {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(message)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm, enabled = texts.confirmEnabled) { Text(texts.confirm) }
        },
        dismissButton = texts.dismiss?.let { label -> { TextButton(onClick = onDismiss) { Text(label) } } }
    )
}

private fun loadingText(current: CoogleState): Int? = when {
    current.dialog != DialogKind.NONE -> null
    current.busy -> R.string.loading_installing_companion
    current.restarting -> R.string.loading_restarting_scopes
    else -> null
}

@Composable
internal fun CouiCoogleLoadingDialog(
    current: CoogleState,
    backdrop: io.github.suqi8.coui.kmp.blur.LayerBackdrop?,
    onClosingChange: (Boolean) -> Unit,
) {
    val currentOnClosingChange by rememberUpdatedState(onClosingChange)
    DisposableEffect(Unit) {
        onDispose { currentOnClosingChange(false) }
    }
    val activeTextRes = loadingText(current)
    var closingTextRes by remember { mutableStateOf<Int?>(null) }
    val shownTextRes = activeTextRes ?: closingTextRes ?: return
    if (activeTextRes != null) SideEffect {
        closingTextRes = activeTextRes
        currentOnClosingChange(true)
    }
    OverlayLoadingDialog(
        show = activeTextRes != null,
        text = stringResource(shownTextRes),
        onDismissFinished = {
            closingTextRes = null
            currentOnClosingChange(false)
        },
        backgroundModifier = Modifier.dialogBackdrop(backdrop),
        backgroundColor = if (backdrop == null) DialogDefaults.backgroundColor() else Color.Transparent,
        materialStroke = backdrop != null,
    )
}

@Composable
internal fun MaterialCoogleLoadingDialog(current: CoogleState) {
    val activeTextRes = loadingText(current) ?: return
    AlertDialog(
        onDismissRequest = {},
        shape = MaterialTheme.shapes.extraLarge,
        text = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 3.dp)
                Text(stringResource(activeTextRes))
            }
        },
        confirmButton = {},
    )
}
