package io.github.zopulus.coogle

import android.content.ComponentName
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.annotation.StringRes
import androidx.core.net.toUri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import io.github.zopulus.coogle.ui.CoogleScreen
import io.github.zopulus.coogle.ui.CoogleState
import io.github.zopulus.coogle.ui.CompanionState
import io.github.zopulus.coogle.ui.DialogKind
import io.github.zopulus.coogle.ui.UiStyle
import io.github.libxposed.service.XposedService
import java.util.concurrent.Executors

class MainActivity : ComponentActivity() {
    companion object {
        // Preserve request order when an Activity is destroyed/recreated with work pending.
        private val worker = Executors.newSingleThreadExecutor()
        private val settingsWorker = Executors.newSingleThreadExecutor()
        private val updateWorker = Executors.newSingleThreadExecutor()
        // Main-thread state survives Activity recreation together with the queued saves.
        private var savingKeys by mutableStateOf(emptySet<String>())
        private var autoCheckedUpdateThisProcess = false
    }
    private var preferences: SharedPreferences? = null
    private var companionCheckedThisResume = false
    private val main = Handler(Looper.getMainLooper())
    private val preferenceRefresh = Runnable { if (!isDestroyed) syncPreferences() }
    private val preferenceListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == null || key in CoogleState.featureKeys) {
            main.removeCallbacks(preferenceRefresh)
            main.post(preferenceRefresh)
        }
    }
    private val autoUpdateCheck = Runnable {
        if (!isDestroyed && state.autoCheckUpdate) checkForUpdate(manual = false)
    }
    private var frameworkResolved = false
    private var activeToast: Toast? = null
    private val connectionTimeout = Runnable {
        if (!frameworkResolved && !isDestroyed) {
            frameworkResolved = true
            state = state.copy(connected = false)
        }
    }
    private val uiCache by lazy { getSharedPreferences("ui_state", MODE_PRIVATE) }
    private var state by mutableStateOf(CoogleState())
    private var uiStyle by mutableStateOf(UiStyle.default)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        uiStyle = UiStyle.fromPreference(uiCache.getString("ui_style", null))
        val cached = if (uiCache.getBoolean("features_saved", false))
            CoogleState.featureKeys.associateWith { FeatureConfig.requested(uiCache, it) } else emptyMap()
        val companion = runCatching { CompanionState.valueOf(uiCache.getString("companion", "UNKNOWN")!!) }
            .getOrDefault(CompanionState.UNKNOWN)
        val autoCheck = uiCache.getBoolean("auto_check_update", true)
        state = state.copy(features = cached, companion = companion, autoCheckUpdate = autoCheck)
        SettingsConnection.connect(this)
        main.postDelayed(connectionTimeout, 700)
        if (autoCheck && !autoCheckedUpdateThisProcess) {
            autoCheckedUpdateThisProcess = true
            main.postDelayed(autoUpdateCheck, 1_600)
        }
        setContent {
            CoogleScreen(state, savingKeys, uiStyle, ::changeSetting, ::grantMissingScopes,
                ::openAssistant, ::changeIconVisibility,
                { showDialog(DialogKind.COMPANION); if (state.connected == true) checkCompanion() },
                ::showDialog,
                { checkForUpdate(manual = true) }, ::changeAutoCheckUpdate, ::dismissUpdateDialog, ::openUrl,
                ::confirmDialog, ::dismissDialog,
                { showDialog(DialogKind.RESTART) }, ::changeUiStyle)
        }
    }

    private fun changeUiStyle(style: UiStyle) {
        if (style == uiStyle) return
        uiCache.edit { putString("ui_style", style.name) }
        uiStyle = style
    }

    override fun onResume() {
        super.onResume()
        companionCheckedThisResume = false
        val scopes = if (preferences != null) SettingsConnection.grantedScopes() else state.grantedScopes
        state = state.copy(assistant = AssistantSelection.summary(this), iconHidden = iconHidden(), grantedScopes = scopes)
        refreshKnownCompanion()
    }

    override fun onDestroy() {
        main.removeCallbacks(connectionTimeout)
        main.removeCallbacks(preferenceRefresh)
        main.removeCallbacks(autoUpdateCheck)
        preferences?.unregisterOnSharedPreferenceChangeListener(preferenceListener)
        SettingsConnection.detach(this)
        super.onDestroy()
    }

    fun onFrameworkChanged(service: XposedService?) {
        if (isDestroyed) return
        preferences?.unregisterOnSharedPreferenceChangeListener(preferenceListener)
        preferences = runCatching { service?.getRemotePreferences(FeatureConfig.GROUP) }.getOrNull()
        preferences?.registerOnSharedPreferenceChangeListener(preferenceListener)
        if (service != null || frameworkResolved) {
            frameworkResolved = true
            main.removeCallbacks(connectionTimeout)
            if (preferences == null) state = state.copy(connected = false) else syncPreferences()
        }
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
            refreshKnownCompanion()
    }

    private fun syncPreferences() {
        val settings = preferences ?: return
        runCatching {
            CoogleState.featureKeys.associateWith { FeatureConfig.requested(settings, it) }
        }
            .onSuccess { values ->
                state = state.copy(
                    connected = true,
                    features = values,
                    grantedScopes = SettingsConnection.grantedScopes(),
                )
                uiCache.edit {
                    putBoolean("features_saved", true)
                    values.forEach { (key, value) -> putBoolean(key, value) }
                }
            }.onFailure { state = state.copy(connected = false) }
    }

    private fun refreshKnownCompanion() {
        if (companionCheckedThisResume) return
        val settings = preferences ?: return
        if (state.companion != CompanionState.UNKNOWN ||
            runCatching { CompanionSettings.shouldCheck(settings) }.getOrDefault(false)) checkCompanion()
    }

    private fun changeSetting(key: String, enabled: Boolean) {
        if (!state.canChangeFeature(key, enabled) || preferences == null || key in savingKeys) return
        if (state.features[key] == enabled) return
        if (enabled && FeatureScopes.required(key).isNotEmpty()) SettingsConnection.requestScopes(key)
        else saveSetting(key, enabled)
    }

    private fun grantMissingScopes(packages: List<String>) {
        if (!state.canInteract || packages.isEmpty()) return
        SettingsConnection.requestPackageScopes(packages)
    }

    fun onScopePending(pending: Boolean) {
        if (!isDestroyed) state = state.copy(scopePending = pending)
    }

    fun onScopeResult(key: String?, errorRes: Int?) {
        if (isDestroyed) return
        syncPreferences()
        if (errorRes != null) { error(getString(errorRes)); return }
        if (key == null) {
            Toast.makeText(this, R.string.toast_scopes_granted, Toast.LENGTH_SHORT).show()
            return
        }
        if (!state.canChangeFeature(key, true) || preferences == null || key in savingKeys) return
        saveSetting(key, true)
    }

    private fun saveSetting(key: String, enabled: Boolean) {
        val settings = preferences ?: return
        if (key in savingKeys) return
        savingKeys += key
        val executor = if (FeaturePolicy.requiresCompanion(key) || key == FeaturePolicy.WALLET) worker else settingsWorker
        executor.execute {
            var supportState: CompanionState? = null
            val result = runCatching {
                if (FeaturePolicy.requiresCompanion(key)) {
                    supportState = CompanionState.valueOf(CompanionSettings.INSTANCE.save(settings, key, enabled))
                } else if (key == FeaturePolicy.WALLET) {
                    WalletSettings.save(enabled, settings.getBoolean(key, false), WalletPayment(applicationContext), WalletNativeGesture(applicationContext)) { value ->
                        settings.edit().putBoolean(key, value).commit()
                    }
                } else if (!FeatureConfig.save(settings, key, enabled)) {
                    throw UserException(R.string.err_save_uncommitted)
                }
            }
            runOnUiThread {
                savingKeys -= key
                if (isDestroyed) return@runOnUiThread
                result.onSuccess {
                    syncPreferences()
                    if (supportState != null) confirmCompanion(supportState)
                    if (key == FeaturePolicy.ANDROID_AUTO) {
                        Toast.makeText(this, R.string.toast_companion_reboot_needed, Toast.LENGTH_LONG).show()
                    }
                }.onFailure { error(it, R.string.err_save_failed) }
            }
        }
    }

    private fun checkCompanion() {
        val settings = preferences ?: return
        if (companionCheckedThisResume || state.busy || state.companionChecking || state.scopePending) return
        state = state.copy(companionChecking = true)
        worker.execute {
            val result = runCatching {
                CompanionState.valueOf(CompanionSettings.INSTANCE.refresh(settings))
            }
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                state = state.copy(companionChecking = false)
                result.onSuccess { installed ->
                    syncPreferences()
                    confirmCompanion(installed)
                }.onFailure {
                    state = state.copy(companionError = failureMessage(it, R.string.err_companion_status_check))
                }
            }
        }
    }

    private fun installCompanion() {
        val settings = preferences ?: return
        if (state.busy || state.restarting || state.scopePending || state.companionChecking) return
        companionCheckedThisResume = false
        state = state.beginCompanionInstall()
        worker.execute {
            val result = runCatching {
                CompanionState.valueOf(CompanionSettings.INSTANCE.install(applicationContext, settings))
            }
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                state = state.copy(busy = false)
                syncPreferences()
                result.onSuccess { installed ->
                    confirmCompanion(installed)
                    showDialog(DialogKind.INSTALLED)
                }.onFailure {
                    // Without root, the cached installation status cannot be reconfirmed.
                    if (it is RootShell.Failure && (it.reason == RootShell.Reason.AUTHORIZATION ||
                        it.reason == RootShell.Reason.UNAVAILABLE))
                        state = state.copy(companionError = failureMessage(it, R.string.err_companion_status))
                    error(it, R.string.err_companion_install_failed)
                }
            }
        }
    }

    private fun confirmCompanion(value: CompanionState) {
        companionCheckedThisResume = true
        state = state.copy(companion = value, companionError = "")
        uiCache.edit { putString("companion", value.name) }
    }

    private fun restartScopes() {
        if (state.restarting || state.busy || state.scopePending) return
        state = state.copy(restarting = true)
        // Capture all ordinary saves already queued, including those from a destroyed Activity.
        val pendingSettings = settingsWorker.submit { }
        worker.execute {
            val result = runCatching {
                pendingSettings.get()
                val command = ScopeRestart.command(SettingsConnection.currentScope(), android.os.Process.myUid() / 100000)
                RootShell.run(command, 20)
            }
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                state = state.copy(restarting = false)
                result.onSuccess {
                    Toast.makeText(this, R.string.toast_scopes_restarted, Toast.LENGTH_LONG).show()
                }.onFailure { error(it, R.string.err_restart_scopes_failed) }
            }
        }
    }

    private fun openAssistant() {
        runCatching { AssistantSelection.open(this) }.onFailure { error(getString(R.string.err_open_assistant_failed)) }
    }

    private fun iconHidden() = packageManager.getComponentEnabledSetting(ComponentName(this, "$packageName.Launcher")) ==
        PackageManager.COMPONENT_ENABLED_STATE_DISABLED

    private fun changeIconVisibility(hidden: Boolean) {
        if (hidden) showDialog(DialogKind.HIDE_ICON) else setIconHidden(false)
    }

    private fun setIconHidden(hidden: Boolean) {
        runCatching {
            packageManager.setComponentEnabledSetting(ComponentName(this, "$packageName.Launcher"),
                if (hidden) PackageManager.COMPONENT_ENABLED_STATE_DISABLED else PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                PackageManager.DONT_KILL_APP)
            state = state.copy(iconHidden = hidden)
        }.onFailure { error(getString(R.string.err_launcher_icon_failed)) }
    }

    private fun confirmDialog() {
        if (state.dialog == DialogKind.COMPANION) {
            installCompanion()
            return
        }
        val dialog = state.dialog
        dismissDialog()
        when (dialog) {
            DialogKind.RESTART -> restartScopes()
            DialogKind.HIDE_ICON -> setIconHidden(true)
            else -> Unit
        }
    }

    private fun showDialog(kind: DialogKind) { state = state.copy(dialog = kind) }
    private fun dismissDialog() { state = state.copy(dialog = DialogKind.NONE) }
    private fun error(message: String) { state = state.copy(dialog = DialogKind.ERROR, dialogText = message) }
    private fun error(failure: Throwable, @StringRes fallbackRes: Int) {
        state = state.copy(dialog = if (failure is RootShell.Failure &&
            failure.reason == RootShell.Reason.AUTHORIZATION) DialogKind.ROOT_REQUIRED else DialogKind.ERROR,
            dialogText = failureMessage(failure, fallbackRes))
    }
    private fun failureMessage(failure: Throwable, @StringRes fallbackRes: Int): String = when (failure) {
        is RootShell.Failure -> getString(failure.messageRes())
        is UserException -> getString(failure.messageRes)
        else -> getString(fallbackRes)
    }
    private fun changeAutoCheckUpdate(enabled: Boolean) {
        uiCache.edit { putBoolean("auto_check_update", enabled) }
        state = state.copy(autoCheckUpdate = enabled)
    }

    private fun dismissUpdateDialog() {
        state = state.copy(availableUpdate = null)
    }

    private fun checkForUpdate(manual: Boolean) {
        if (state.checkingUpdate) return
        if (manual) state = state.copy(checkingUpdate = true)
        updateWorker.execute {
            val result = AppUpdateChecker.checkLatestRelease()
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                state = state.copy(checkingUpdate = false)
                when (result) {
                    is UpdateCheckResult.UpdateAvailable -> state = state.copy(availableUpdate = result.info)
                    UpdateCheckResult.UpToDate -> if (manual) showShortToast(getString(R.string.toast_update_latest))
                    UpdateCheckResult.NoReleaseYet -> if (manual) showShortToast(getString(R.string.toast_update_no_release))
                    is UpdateCheckResult.Failed -> if (manual) showShortToast(getString(R.string.toast_update_failed, result.message))
                }
            }
        }
    }

    private fun showShortToast(message: String) {
        activeToast?.cancel()
        activeToast = Toast.makeText(this, message, Toast.LENGTH_SHORT).also { it.show() }
    }

    private fun openUrl(url: String) {
        runCatching { startActivity(Intent(Intent.ACTION_VIEW, url.toUri())) }
            .onFailure { error(getString(R.string.err_open_url_failed, url.removePrefix("https://"))) }
    }

    private inline fun SharedPreferences.edit(block: SharedPreferences.Editor.() -> Unit) {
        edit().apply(block).apply()
    }
}
