package io.github.zopulus.coogle.ui

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.unit.dp
import io.github.suqi8.coui.kmp.basic.TopTips
import io.github.zopulus.coogle.FeaturePolicy
import io.github.zopulus.coogle.R

@Composable
internal fun PrivacyPage(
    state: CoogleState,
    onBack: () -> Unit,
    onSetting: (String, Boolean) -> Unit,
    onGrantMissingScopes: (List<String>) -> Unit,
    onInfo: (DialogKind) -> Unit,
) {
    if (LocalUiStyle.current == UiStyle.COUI) {
        CouiPrivacyPage(
            state = state,
            onBack = onBack,
            onSetting = onSetting,
            onGrantMissingScopes = onGrantMissingScopes,
            onInfo = onInfo,
        )
    } else {
        MaterialPrivacyPage(
            state = state,
            onBack = onBack,
            onSetting = onSetting,
            onGrantMissingScopes = onGrantMissingScopes,
            onInfo = onInfo,
        )
    }
}

@Composable
private fun CouiPrivacyPage(
    state: CoogleState,
    onBack: () -> Unit,
    onSetting: (String, Boolean) -> Unit,
    onGrantMissingScopes: (List<String>) -> Unit,
    onInfo: (DialogKind) -> Unit,
) {
    val listState = rememberLazyListState()
    val missing = state.privacyMissingScopes
    val canGrant = state.canInteract
    CouiPageScaffold(
        title = stringResource(R.string.pref_privacy_title),
        onBack = onBack,
    ) { pagePadding, scrollBehavior, horizontalPadding ->
        CouiPageList(listState, pagePadding, scrollBehavior) {
            if (state.connected == true && missing.isNotEmpty()) {
                item(key = "privacy_missing_scopes") {
                    TopTips(
                        text = stringResource(R.string.summary_missing_scopes, formatScopeList(missing)),
                        actionText = stringResource(R.string.action_grant_scopes),
                        onAction = { if (canGrant) onGrantMissingScopes(missing) },
                        modifier = Modifier.padding(horizontal = horizontalPadding).padding(bottom = 16.dp),
                    )
                }
            }
            couiGroup("privacy_restrictions", R.string.privacy_group_restrictions, horizontalPadding) {
                privacyRestrictionRows(state, onSetting, onInfo)
            }
        }
    }
}

@Composable
private fun MaterialPrivacyPage(
    state: CoogleState,
    onBack: () -> Unit,
    onSetting: (String, Boolean) -> Unit,
    onGrantMissingScopes: (List<String>) -> Unit,
    onInfo: (DialogKind) -> Unit,
) {
    val missing = state.privacyMissingScopes
    val canGrant = state.canInteract
    MaterialSubPageScaffold(
        title = stringResource(R.string.pref_privacy_title),
        onBack = onBack,
    ) {
        if (state.connected == true && missing.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            MaterialSettingRow(
                index = 0,
                count = 1,
                icon = ControlIcons.OutlinedExtension,
                title = stringResource(R.string.summary_missing_scopes, formatScopeList(missing)),
                summary = stringResource(R.string.action_grant_scopes),
                onClick = { onGrantMissingScopes(missing) },
                enabled = canGrant,
            )
        }
        MaterialGroup(stringResource(R.string.privacy_group_restrictions)) {
            privacyRestrictionRows(state, onSetting, onInfo)
        }
        Spacer(Modifier.height(24.dp))
    }
}

private fun SettingsGroupBuilder.privacyRestrictionRows(
    state: CoogleState,
    onSetting: (String, Boolean) -> Unit,
    onInfo: (DialogKind) -> Unit,
) {
    item(FeaturePolicy.PRIVACY_LOCATION) { index, count ->
        val icon = if (LocalUiStyle.current == UiStyle.COUI)
            ImageVector.vectorResource(R.drawable.ic_privacy_location_coui)
        else ControlIcons.LocationOff
        FeatureToggle(
            index = index,
            count = count,
            key = FeaturePolicy.PRIVACY_LOCATION,
            icon = icon,
            title = stringResource(R.string.pref_privacy_location_title),
            summary = stringResource(R.string.pref_privacy_location_summary),
            state = state,
            onSetting = onSetting,
            onInfo = { onInfo(DialogKind.PRIVACY_LOCATION_INFO) },
        )
    }
    item(FeaturePolicy.PRIVACY_NETWORK) { index, count ->
        val icon = if (LocalUiStyle.current == UiStyle.COUI)
            ImageVector.vectorResource(R.drawable.ic_privacy_network_coui)
        else ControlIcons.WifiOff
        FeatureToggle(
            index = index,
            count = count,
            key = FeaturePolicy.PRIVACY_NETWORK,
            icon = icon,
            title = stringResource(R.string.pref_privacy_network_title),
            summary = stringResource(R.string.pref_privacy_network_summary),
            state = state,
            onSetting = onSetting,
            onInfo = { onInfo(DialogKind.PRIVACY_NETWORK_INFO) },
        )
    }
    item(FeaturePolicy.PRIVACY_PHONE_NUMBER) { index, count ->
        val icon = if (LocalUiStyle.current == UiStyle.COUI)
            ImageVector.vectorResource(R.drawable.ic_privacy_phone_coui)
        else ControlIcons.PhoneDisabled
        FeatureToggle(
            index = index,
            count = count,
            key = FeaturePolicy.PRIVACY_PHONE_NUMBER,
            icon = icon,
            title = stringResource(R.string.pref_privacy_phone_title),
            summary = stringResource(R.string.pref_privacy_phone_summary),
            state = state,
            onSetting = onSetting,
            onInfo = { onInfo(DialogKind.PRIVACY_PHONE_INFO) },
        )
    }
}
