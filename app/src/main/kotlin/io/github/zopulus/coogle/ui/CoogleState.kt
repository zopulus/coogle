package io.github.zopulus.coogle.ui

import androidx.annotation.StringRes
import io.github.zopulus.coogle.AppUpdateInfo
import io.github.zopulus.coogle.FeaturePolicy
import io.github.zopulus.coogle.FeatureScopes
import io.github.zopulus.coogle.R

enum class CompanionState(@StringRes val summaryRes: Int) {
    UNKNOWN(R.string.companion_unknown),
    MISSING(R.string.companion_missing),
    DISABLED(R.string.companion_disabled),
    UPDATE_REQUIRED(R.string.companion_update_required),
    UPDATE_AVAILABLE(R.string.companion_update_available),
    READY(R.string.companion_ready),
    MISMATCH(R.string.companion_mismatch),
    PENDING(R.string.companion_pending)
}

enum class DialogKind { NONE, COMPANION, COMPANION_INFO, HEY_GOOGLE_INFO, INSTALLED, RESTART, HIDE_ICON, ERROR, ROOT_REQUIRED }

data class CoogleState(
    val connected: Boolean? = null,
    val readFailed: Boolean = false,
    val features: Map<String, Boolean> = emptyMap(),
    // Display in-flight values without publishing them to the persisted feature cache.
    val pendingChanges: Map<String, Boolean> = emptyMap(),
    val grantedScopes: Set<String>? = null,
    val busy: Boolean = false,
    val restarting: Boolean = false,
    val scopePending: Boolean = false,
    val assistant: String? = null,
    val companion: CompanionState = CompanionState.UNKNOWN,
    val companionChecking: Boolean = false,
    val companionError: String = "",
    @get:StringRes val detectorSummary: Int? = null,
    val restartTargets: List<String> = emptyList(),
    val iconHidden: Boolean = false,
    val autoCheckUpdate: Boolean = true,
    val checkingUpdate: Boolean = false,
    val availableUpdate: AppUpdateInfo? = null,
    val dialog: DialogKind = DialogKind.NONE,
    val dialogText: String = "",
) {
    @get:StringRes val navigationSummaryRes: Int get() = if (companion == CompanionState.MISSING)
        R.string.pref_navigation_summary_need_companion else R.string.pref_navigation_summary
    private val companionReadyForFeatures: Boolean get() = companion == CompanionState.READY ||
        companion == CompanionState.PENDING || companion == CompanionState.MISMATCH || companion == CompanionState.UPDATE_AVAILABLE
    val controlsEnabled: Boolean get() = connected == true && !busy && !restarting
    val canInteract: Boolean get() = controlsEnabled && !scopePending
    fun canChangeFeature(key: String, enabled: Boolean): Boolean =
        controlsEnabled &&
            (!FeaturePolicy.requiresCompanion(key) || !enabled || companionReadyForFeatures)

    @get:StringRes val heySummaryRes: Int get() = if (companion == CompanionState.UNKNOWN || companion == CompanionState.MISSING)
        R.string.pref_hey_google_summary_need_companion else R.string.pref_hey_google_summary

    @get:StringRes val autoSummaryRes: Int get() = if (companion == CompanionState.UNKNOWN || companion == CompanionState.MISSING)
        R.string.pref_android_auto_summary_need_companion else R.string.pref_android_auto_summary

    fun missingScopesFor(key: String): List<String> =
        if (connected == true && features[key] == true && grantedScopes != null &&
            (key != FeaturePolicy.SIGNAL_MODEL || features[FeaturePolicy.HEY_GOOGLE] == true))
            FeatureScopes.missing(key, grantedScopes)
        else emptyList()

    val allMissingEnabledScopes: List<String> get() = buildList {
        for (key in featureKeys) {
            for (pkg in missingScopesFor(key)) if (pkg !in this) add(pkg)
        }
    }

    val enabledFeatureCount: Int get() =
        featuresPageKeys.count { features[it] == true }

    val totalFeatureCount: Int get() =
        featuresPageKeys.size

    @get:StringRes val companionDialogTitleRes: Int get() = when (companion) {
        CompanionState.UPDATE_REQUIRED, CompanionState.UPDATE_AVAILABLE -> R.string.dialog_update_companion_title
        CompanionState.READY, CompanionState.PENDING, CompanionState.MISMATCH, CompanionState.DISABLED -> R.string.dialog_reinstall_companion_title
        CompanionState.UNKNOWN, CompanionState.MISSING -> R.string.dialog_install_companion_title
    }

    @get:StringRes val companionConfirmRes: Int get() = when (companion) {
        CompanionState.UPDATE_REQUIRED, CompanionState.UPDATE_AVAILABLE -> R.string.dialog_confirm_update_companion
        CompanionState.READY, CompanionState.PENDING, CompanionState.MISMATCH, CompanionState.DISABLED -> R.string.dialog_confirm_reinstall_companion
        CompanionState.UNKNOWN, CompanionState.MISSING -> R.string.dialog_confirm_install_companion
    }

    companion object {
        private val featuresPageKeys = listOf(
            FeaturePolicy.HEY_GOOGLE,
            FeaturePolicy.SIGNAL_MODEL,
            FeaturePolicy.NAVIGATION,
            FeaturePolicy.SEARCH_BAR,
            FeaturePolicy.LENS,
            FeaturePolicy.ACTION_BUTTON_LENS,
            FeaturePolicy.GALLERY_LENS,
            FeaturePolicy.WALLET,
            FeaturePolicy.ANDROID_AUTO,
            FeaturePolicy.QUICK_ENTRIES,
        )
        val featureKeys = featuresPageKeys + listOf(FeaturePolicy.GMS, FeaturePolicy.GOOGLE_ENTRY)
    }
}
