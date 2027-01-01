package io.github.zopulus.coogle

import android.content.ComponentName
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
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
import java.lang.ref.WeakReference
import java.util.ArrayDeque
import java.util.concurrent.Executors

class MainActivity : ComponentActivity() {
    companion object {
        // Preserve request order when an Activity is destroyed/recreated with work pending.
        private val worker = Executors.newSingleThreadExecutor()
        private val settingsWorker = Executors.newSingleThreadExecutor()
        private val updateWorker = Executors.newSingleThreadExecutor()
        private val mainHandler = Handler(Looper.getMainLooper())
        // Main-thread state survives Activity recreation together with the queued work.
        private var activeInstance = WeakReference<MainActivity>(null)
        private val pendingUiEvents = ArrayDeque<MainActivity.() -> Unit>()
        private var pendingChanges by mutableStateOf(emptyMap<String, Boolean>())
        private var busyState by mutableStateOf(false)
        private var restartingState by mutableStateOf(false)
        private var companionCheckingState by mutableStateOf(false)
        private var checkingUpdateState by mutableStateOf(false)
        private var updateInFlight = false
        private var updateManualRequested = false
        private val queuedEnables = linkedSetOf<String>()
        private val pendingReloads = linkedSetOf<String>()
        private const val UPDATE_INTERVAL_MS = 6 * 60 * 60 * 1000L
        private var autoCheckedUpdateThisProcess = false

        private fun dispatchToActivity(action: MainActivity.() -> Unit) {
            val current = activeInstance.get()?.takeUnless { it.isDestroyed }
            if (current != null) {
                current.action()
            } else {
                while (pendingUiEvents.size >= 8) pendingUiEvents.removeFirst()
                pendingUiEvents.addLast(action)
            }
        }
    }
    private var preferences: SharedPreferences? = null
    private var lastCompanionCheck: Long? = null
    private val main = mainHandler
    private val preferenceRefresh = Runnable { if (!isDestroyed) syncPreferences() }
    private val preferenceListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == null || key in CoogleState.featureKeys) {
            main.removeCallbacks(preferenceRefresh)
            main.post(preferenceRefresh)
        }
    }
    private val autoUpdateCheck = Runnable {
        if (!isDestroyed && state.autoCheckUpdate && !autoCheckedUpdateThisProcess) {
            checkForUpdate(manual = false)
        }
    }
    private var frameworkResolved = false
    private var scopeRead = 0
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
        activeInstance = WeakReference(this)
        enableEdgeToEdge()
        uiStyle = UiStyle.fromPreference(uiCache.getString("ui_style", null))
        val cached = if (uiCache.getBoolean("features_saved", false))
            CoogleState.featureKeys.associateWith { FeatureConfig.requested(uiCache, it) } else emptyMap()
        val companion = runCatching { CompanionState.valueOf(uiCache.getString("companion", "UNKNOWN")!!) }
            .getOrDefault(CompanionState.UNKNOWN)
        val autoCheck = uiCache.getBoolean("auto_check_update", true)
        state = state.copy(features = cached, companion = companion, autoCheckUpdate = autoCheck)
        SettingsConnection.connect(this)
        if (!frameworkResolved) main.postDelayed(connectionTimeout, 2_500)
        val sinceUpdate = System.currentTimeMillis() - uiCache.getLong("last_update_check", 0)
        if (autoCheck && !autoCheckedUpdateThisProcess && sinceUpdate !in 0L until UPDATE_INTERVAL_MS) {
            main.postDelayed(autoUpdateCheck, 1_600)
        }
        setContent {
            CoogleScreen(effectiveState(), uiStyle, ::changeSetting, ::grantMissingScopes,
                ::openAssistant, ::openPowerButton, ::changeIconVisibility,
                {
                    state = state.copy(dialog = DialogKind.COMPANION, detectorSummary = null)
                    if (state.connected == true) checkCompanion()
                },
                ::showDialog,
                { checkForUpdate(manual = true) }, ::changeAutoCheckUpdate, ::dismissUpdateDialog, ::openUrl,
                ::confirmDialog, ::dismissDialog,
                { showDialog(DialogKind.RESTART) },
                ::changeUiStyle)
        }
    }

    private fun changeUiStyle(style: UiStyle) {
        if (style == uiStyle) return
        uiCache.edit { putString("ui_style", style.name) }
        uiStyle = style
    }

    override fun onResume() {
        super.onResume()
        // Returning from another settings instance does not call onCreate again.
        if (activeInstance.get() !== this) {
            activeInstance = WeakReference(this)
            SettingsConnection.connect(this)
        }
        if (pendingUiEvents.isNotEmpty()) {
            main.post {
                if (!isDestroyed && activeInstance.get() === this) {
                    while (pendingUiEvents.isNotEmpty()) {
                        pendingUiEvents.removeFirst().invoke(this)
                    }
                }
            }
        }
        state = state.copy(assistant = AssistantSelection.summary(this), iconHidden = iconHidden())
        if (state.readFailed) {
            onFrameworkChanged(SettingsConnection.currentService())
        } else {
            if (preferences != null) refreshScopes()
            refreshKnownCompanion()
        }
    }

    fun refreshScopes() {
        val source = SettingsConnection.currentService() ?: return
        val request = ++scopeRead
        settingsWorker.execute {
            val granted = SettingsConnection.grantedScopes(source)
            main.post {
                if (!isDestroyed && request == scopeRead && source === SettingsConnection.currentService() &&
                    state.connected == true) {
                    state = state.copy(grantedScopes = granted, scopeReadFailed = granted == null)
                    if (granted != null && canShowReminder()) {
                        showScopeReminder(SettingsConnection.confirmLateGrants(granted))
                    }
                }
            }
        }
    }

    private fun effectiveState(): CoogleState = state.copy(
        pendingChanges = pendingChanges,
        restartTargets = if (state.dialog == DialogKind.RESTART) pendingReloads.toList() else emptyList(),
        busy = busyState,
        restarting = restartingState,
        companionChecking = companionCheckingState,
        checkingUpdate = checkingUpdateState,
    )

    override fun onDestroy() {
        if (activeInstance.get() === this) activeInstance.clear()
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
        scopeRead++
        if (service == null) queuedEnables.clear()
        lastCompanionCheck = null
        preferences = runCatching {
            service?.getRemotePreferences(FeatureConfig.GROUP)?.also {
                it.registerOnSharedPreferenceChangeListener(preferenceListener)
            }
        }.getOrNull()
        if (service != null || frameworkResolved) {
            frameworkResolved = true
            main.removeCallbacks(connectionTimeout)
            state = state.copy(grantedScopes = null, scopeReadFailed = false, readFailed = service != null && preferences == null)
            if (preferences == null) state = state.copy(connected = false)
            else syncPreferences(refreshScopes = lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
        }
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
            refreshKnownCompanion()
    }

    private fun syncPreferences(refreshScopes: Boolean = false) {
        main.removeCallbacks(preferenceRefresh)
        val settings = preferences ?: return
        runCatching {
            CoogleState.featureKeys.associateWith { FeatureConfig.requested(settings, it) }
        }
            .onSuccess { values ->
                val changed = values != state.features
                state = state.copy(
                    connected = true,
                    features = values,
                    readFailed = false,
                )
                if (refreshScopes) this.refreshScopes()
                if (changed) uiCache.edit {
                    putBoolean("features_saved", true)
                    values.forEach { (key, value) -> putBoolean(key, value) }
                }
            }.onFailure { state = state.copy(connected = false, readFailed = true, grantedScopes = null) }
    }

    private fun refreshKnownCompanion() {
        if (lastCompanionCheck?.let { SystemClock.elapsedRealtime() - it < 15_000 } == true) return
        val settings = preferences ?: return
        if (state.companion != CompanionState.UNKNOWN ||
            runCatching { CompanionSettings.shouldCheck(settings) }.getOrDefault(false)) checkCompanion()
    }

    private fun changeSetting(key: String, enabled: Boolean) {
        val current = effectiveState()
        if (!current.canChangeFeature(key, enabled) || preferences == null || key in pendingChanges) return
        if (current.features[key] == enabled) return
        val required = if (enabled) FeatureScopes.required(key) else emptyList()
        when {
            required.isEmpty() -> saveSetting(key, enabled)
            current.scopePending -> queuedEnables.add(key)
            else -> SettingsConnection.requestScopes(key, required, settingsWorker)
        }
    }

    private fun grantMissingScopes(packages: List<String>) {
        if (!effectiveState().canInteract) return
        if (state.scopeReadFailed) refreshScopes()
        else if (packages.isNotEmpty()) SettingsConnection.requestScopes(null, packages, settingsWorker)
    }

    fun onScopePending(pending: Boolean) {
        if (!isDestroyed) state = state.copy(scopePending = pending)
    }

    fun onScopeResult(key: String?, errorRes: Int?, granted: Set<String>?, due: Set<String>) {
        if (isDestroyed) return SettingsConnection.finishReminder(due, false)
        if (granted != null) {
            scopeRead++
            state = state.copy(grantedScopes = granted, scopeReadFailed = false)
        } else refreshScopes()
        when {
            errorRes != null -> {
                error(getString(errorRes))
                showScopeReminder(due)
            }
            key == null && due.isEmpty() -> showShortToast(getString(R.string.toast_scopes_granted))
            key == null -> showScopeReminder(due)
            effectiveState().canChangeFeature(key, true) -> saveSetting(key, true, due)
            else -> showScopeReminder(due)
        }
        while (!state.scopePending && queuedEnables.isNotEmpty()) {
            val next = queuedEnables.first()
            queuedEnables.remove(next)
            if (next != key) changeSetting(next, true)
        }
    }

    private fun canShowReminder() = activeInstance.get() === this && !isDestroyed &&
        lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)

    private fun showScopeReminder(due: Set<String>, message: Int = R.string.scope_partial_reboot) {
        if (due.isEmpty()) return
        val visible = canShowReminder()
        // Ordinary status toasts cancel one another. Keep the reboot notice independent.
        if (visible) Toast.makeText(this, getString(message), Toast.LENGTH_LONG).show()
        SettingsConnection.finishReminder(due, visible)
    }

    private fun saveSetting(key: String, enabled: Boolean, due: Set<String> = emptySet()) {
        val settings = preferences ?: return showScopeReminder(due)
        if (key in pendingChanges) return showScopeReminder(due)
        val appContext = applicationContext
        pendingChanges += key to enabled
        val executor = if (FeaturePolicy.requiresCompanion(key) || key == FeaturePolicy.WALLET) worker else settingsWorker
        executor.execute {
            var supportState: CompanionState? = null
            val result = runCatching {
                if (FeaturePolicy.requiresCompanion(key)) {
                    supportState = CompanionState.valueOf(CompanionSettings.INSTANCE.save(appContext, settings, key, enabled))
                } else if (key == FeaturePolicy.WALLET) {
                    WalletSettings.save(enabled, settings.getBoolean(key, false), WalletPayment(appContext), WalletNativeGesture(appContext)) { value ->
                        settings.edit().putBoolean(key, value).commit()
                    }
                } else {
                    FeatureConfig.save(settings, key, enabled)
                }
            }
            mainHandler.post {
                pendingChanges -= key
                // Never leave a reservation in the bounded queue of ordinary UI events.
                if (due.isNotEmpty()) {
                    val target = activeInstance.get()
                    if (target == null) SettingsConnection.finishReminder(due, false)
                    else target.showScopeReminder(due, when {
                        result.isFailure -> R.string.scope_partial_reboot
                        supportState == CompanionState.PENDING -> R.string.toast_companion_reboot_needed
                        else -> R.string.toast_system_reboot_needed
                    })
                }
                dispatchToActivity {
                    syncPreferences()
                    result.onSuccess {
                        if (supportState != null) confirmCompanion(supportState)
                        if (due.isNotEmpty()) return@onSuccess
                        if (supportState == CompanionState.PENDING) {
                            showShortToast(getString(R.string.toast_companion_reboot_needed))
                        } else if (FeaturePolicy.requiresReboot(key)) {
                            showShortToast(getString(R.string.toast_system_reboot_needed))
                        } else {
                            val targets = FeatureScopes.reloadTargets(key)
                            if (targets.isNotEmpty()) {
                                pendingReloads.addAll(targets)
                                showShortToast(getString(R.string.toast_reload_affected))
                            }
                        }
                    }.onFailure { error(it, R.string.err_save_failed) }
                }
            }
        }
    }

    private fun checkCompanion() {
        val settings = preferences ?: return
        if (busyState || companionCheckingState || state.scopePending) return
        companionCheckingState = true
        worker.execute {
            val result = runCatching {
                CompanionState.valueOf(CompanionSettings.INSTANCE.refresh(settings))
            }
            mainHandler.post {
                companionCheckingState = false
                dispatchToActivity {
                    result.onSuccess { installed ->
                        syncPreferences()
                        confirmCompanion(installed)
                        if (state.dialog == DialogKind.COMPANION && installed != CompanionState.DISABLED &&
                            installed != CompanionState.MISSING && state.features[FeaturePolicy.HEY_GOOGLE] == true)
                            readDetector()
                    }.onFailure {
                        lastCompanionCheck = null
                        state = state.copy(companionError = failureMessage(it, R.string.err_companion_status_check))
                    }
                }
            }
        }
    }

    private var detectorRequest = 0
    private fun readDetector() {
        val request = ++detectorRequest
        worker.execute {
            val summary = when (runCatching { CompanionInstaller.detectorState() }.getOrNull()) {
                "dsp" -> R.string.detector_dsp
                "software" -> R.string.detector_software
                "inactive" -> R.string.detector_inactive
                else -> R.string.detector_unknown
            }
            mainHandler.post {
                if (!isDestroyed && detectorRequest == request && state.dialog == DialogKind.COMPANION)
                    state = state.copy(detectorSummary = summary)
            }
        }
    }

    private fun installCompanion() {
        val settings = preferences ?: return
        if (busyState || restartingState || state.scopePending || companionCheckingState) return
        val appContext = applicationContext
        lastCompanionCheck = null
        busyState = true
        dismissDialog()
        worker.execute {
            val result = runCatching {
                CompanionState.valueOf(CompanionSettings.INSTANCE.install(appContext, settings))
            }
            mainHandler.post {
                busyState = false
                dispatchToActivity {
                    syncPreferences()
                    result.onSuccess { installed ->
                        confirmCompanion(installed)
                        showDialog(DialogKind.INSTALLED)
                    }.onFailure {
                        val syncFailed = it is UserException && it.messageRes == R.string.err_companion_sync
                        if (syncFailed) {
                            state = state.copy(companion = CompanionState.PENDING)
                            uiCache.edit { putString("companion", CompanionState.PENDING.name) }
                        }
                        if (RootShell.commandNotStarted(it) || syncFailed)
                            state = state.copy(companionError = failureMessage(it, R.string.err_companion_status))
                        error(it, R.string.err_companion_install_failed)
                    }
                }
            }
        }
    }

    private fun confirmCompanion(value: CompanionState) {
        lastCompanionCheck = SystemClock.elapsedRealtime()
        state = state.copy(companion = value, companionError = "")
        uiCache.edit { putString("companion", value.name) }
    }

    private fun restartScopes() {
        if (!effectiveState().canRestartScopes) return
        val userId = android.os.Process.myUid() / 100000
        val targets = pendingReloads.toList()
        restartingState = true
        worker.execute {
            val result = runCatching {
                val granted = SettingsConnection.currentScope()
                val selected = if (targets.isEmpty()) granted else targets.filter { it in granted }
                val command = ScopeRestart.command(selected, userId)
                RootShell.run(command, 20)
            }
            mainHandler.post {
                restartingState = false
                if (result.isSuccess) pendingReloads.clear()
                dispatchToActivity {
                    result.onSuccess {
                        Toast.makeText(this, R.string.toast_scopes_restarted, Toast.LENGTH_LONG).show()
                    }.onFailure { error(it, R.string.err_restart_scopes_failed) }
                }
            }
        }
    }

    private fun openAssistant() {
        runCatching { AssistantSelection.open(this) }.onFailure { error(getString(R.string.err_open_assistant_failed)) }
    }

    // Exported AOSP page; Coogle's Settings hooks bridge its choice to the ColorOS power-key settings.
    private fun openPowerButton() {
        runCatching { startActivity(Intent("android.settings.ACTION_POWER_MENU_SETTINGS")) }
            .onFailure { error(getString(R.string.err_open_power_button_failed)) }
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

    private fun showDialog(kind: DialogKind) {
        state = state.copy(dialog = kind)
    }
    private fun dismissDialog() {
        detectorRequest++
        state = state.copy(dialog = DialogKind.NONE)
    }
    private fun error(message: String) { state = state.copy(dialog = DialogKind.ERROR, dialogText = message) }
    private fun error(failure: Throwable, @StringRes fallbackRes: Int) {
        state = state.copy(dialog = if (failure is RootShell.Failure &&
            failure.reason == RootShell.Reason.AUTHORIZATION) DialogKind.ROOT_REQUIRED else DialogKind.ERROR,
            dialogText = failureMessage(failure, fallbackRes))
    }
    private fun failureMessage(failure: Throwable, @StringRes fallbackRes: Int): String = when (failure) {
        is RootShell.Failure -> getString(failure.messageRes(fallbackRes))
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
        autoCheckedUpdateThisProcess = true
        if (updateInFlight) {
            if (manual && !updateManualRequested) {
                updateManualRequested = true
                checkingUpdateState = true
            }
            return
        }
        updateInFlight = true
        updateManualRequested = manual
        if (manual) checkingUpdateState = true
        updateWorker.execute {
            val result = AppUpdateChecker.checkLatestRelease()
            if (result !is UpdateCheckResult.Failed) uiCache.edit {
                putLong("last_update_check", System.currentTimeMillis())
            }
            mainHandler.post {
                val wasManual = updateManualRequested
                updateInFlight = false
                updateManualRequested = false
                checkingUpdateState = false
                dispatchToActivity {
                    when (result) {
                        is UpdateCheckResult.UpdateAvailable -> {
                            if (wasManual || state.autoCheckUpdate) state = state.copy(availableUpdate = result.info)
                        }
                        UpdateCheckResult.UpToDate -> if (wasManual) showShortToast(getString(R.string.toast_update_latest))
                        UpdateCheckResult.NoReleaseYet -> if (wasManual) showShortToast(getString(R.string.toast_update_no_release))
                        is UpdateCheckResult.Failed -> if (wasManual) showShortToast(getString(R.string.toast_update_failed, result.message))
                    }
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
