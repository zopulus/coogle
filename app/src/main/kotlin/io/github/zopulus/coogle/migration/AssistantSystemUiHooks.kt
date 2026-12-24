// Derived from MiToverG422/ONextBox, commit 1ce6ad3559c9c6ba33f8d8179b1ede55198961e2. GPL-3.0. See LICENSE and NOTICE.txt.
package io.github.zopulus.coogle.migration

import android.app.Application
import android.app.ActivityManager
import android.content.Context
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import io.github.libxposed.api.XposedInterface
import io.github.zopulus.coogle.FeatureConfig
import io.github.zopulus.coogle.FeaturePolicy
import io.github.zopulus.coogle.migration.compat.ModernHookBridge as XposedBridge
import io.github.zopulus.coogle.migration.compat.ModernReflect as XposedHelpers
import java.util.ArrayDeque
import io.github.zopulus.coogle.migration.AssistantFeatureHooks.hookNativeAssistantFeatureRoute
import io.github.zopulus.coogle.migration.AssistantFeatureHooks.hookGoogleAssistantAppFeature
import io.github.zopulus.coogle.migration.AssistantFeatureHooks.hookContextualSearchSystemFeature
import io.github.zopulus.coogle.migration.AssistantFeatureHooks.resolveStaticBooleanField
import io.github.zopulus.coogle.migration.AssistantPowerHooks.isPowerAssistantEnabled
import io.github.zopulus.coogle.migration.ContextualSearchHooks.triggerCircleToSearchC17
import io.github.zopulus.coogle.migration.AssistantRuntime.SYSTEM_UI_PACKAGE
import io.github.zopulus.coogle.migration.AssistantRuntime.SYSTEM_QUICK_TURN_ON_VOICE_ASSISTANT
import io.github.zopulus.coogle.migration.AssistantRuntime.SECURE_ASSISTANT_TUTORIAL_STARTED
import io.github.zopulus.coogle.migration.AssistantRuntime.INVOCATION_TYPE_GESTURE_CORNER_ASSISTANT
import io.github.zopulus.coogle.migration.AssistantRuntime.INVOCATION_TYPE_POWER_BUTTON_LONG_PRESS
import io.github.zopulus.coogle.migration.AssistantRuntime.INVOCATION_TYPE_CIRCLE_TO_SEARCH
import io.github.zopulus.coogle.migration.AssistantRuntime.INVOCATION_TYPE_CIRCLE_TO_SEARCH_ALTERNATE
import io.github.zopulus.coogle.migration.AssistantRuntime.findContext
import io.github.zopulus.coogle.migration.AssistantRuntime.findSystemContext
import io.github.zopulus.coogle.migration.AssistantRuntime.resolveDefaultAssistant
import io.github.zopulus.coogle.migration.AssistantRuntime.isGestureCircleToSearchEnabled
import io.github.zopulus.coogle.migration.AssistantRuntime.isGestureCornerAssistantEnabled
import io.github.zopulus.coogle.migration.AssistantRuntime.log
import io.github.zopulus.coogle.migration.AssistantRuntime.installedHooks
import io.github.zopulus.coogle.migration.AssistantRuntime.systemContext

internal object AssistantSystemUiHooks {
    fun hookSystemUi(classLoader: ClassLoader) {
        hookSystemUiAttachRetry()
        hookSystemUiExperimentalRoutes(classLoader)
    }
    /** Contextual-search permission and feature gates. */
    private fun hookSystemUiExperimentalRoutes(classLoader: ClassLoader) {
        val nativeCircleEnabled = FeatureConfig.enabled(FeaturePolicy.NAVIGATION)
        hookNativeAssistantFeatureRoute(SYSTEM_UI_PACKAGE, classLoader)
        hookSystemUiBreenoAssistantFeature(classLoader)
        hookGoogleAssistantAppFeature(classLoader)
        hookSystemUiAssistantTutorialState(classLoader)
        if (nativeCircleEnabled) {
            hookContextualSearchSystemFeature(SYSTEM_UI_PACKAGE, classLoader)
            hookNativeCircleSystemUi(classLoader)
        }
        LiveCaptionHooks.hookSystemUi(classLoader)
        hookNativeAssistantSystemUiGate(classLoader)
    }
    /** Keep the international one-time tutorial complete instead of resetting it on every radio change. */
    private fun hookSystemUiAssistantTutorialState(classLoader: ClassLoader) {
        val observerClass = XposedHelpers.findClassIfExists(
            "com.oplus.systemui.shutdown.observer.AssistSettingObserver",
            classLoader,
        )
        if (observerClass != null) {
            val key = "systemui:assistant-tutorial-observer"
            if (installedHooks.add(key)) {
                runCatching {
                    XposedBridge.hookAllInterceptors(observerClass, "onChange") { null }
                }.onFailure {
                    installedHooks.remove(key)
                    log("Failed to suppress the domestic tutorial reset", it)
                }
            }
        }

        val managerClass = XposedHelpers.findClassIfExists(
            "com.oplus.systemui.shutdown.AssistManagerImpl",
            classLoader,
        ) ?: return
        val key = "systemui:assistant-tutorial-migration"
        if (!installedHooks.add(key)) return
        runCatching {
            XposedBridge.atomic {
                managerClass.declaredConstructors.forEach { constructor ->
                    XposedBridge.hookInterceptor(constructor) { chain ->
                        val result = chain.proceed()
                        val context = chain.args.firstOrNull() as? Context
                            ?: findContext(chain.thisObject)
                            ?: return@hookInterceptor result
                        val resolver = context.contentResolver
                        val stored = Settings.Secure.getString(
                            resolver,
                            SECURE_ASSISTANT_TUTORIAL_STARTED,
                        )
                        if (stored == "0" &&
                            Settings.System.getInt(
                                resolver,
                                SYSTEM_QUICK_TURN_ON_VOICE_ASSISTANT,
                                1,
                            ) != 0 &&
                            resolveDefaultAssistant(context) != null
                        ) {
                            Settings.Secure.putInt(
                                resolver,
                                SECURE_ASSISTANT_TUTORIAL_STARTED,
                                1,
                            )
                            log("Migrated the already-seen C17 assistant tutorial state")
                        }
                        result
                    }
                }
            }
        }.onFailure {
            installedHooks.remove(key)
            log("Failed to migrate the assistant tutorial state", it)
        }
    }
    private fun hookSystemUiBreenoAssistantFeature(classLoader: ClassLoader) {
        val featureClass = XposedHelpers.findClassIfExists(
            "com.oplusos.systemui.common.feature.ShutdownFeatureOption",
            classLoader,
        ) ?: return
        val key = "systemui:disable-breeno-power-assistant"
        if (!installedHooks.add(key)) return
        runCatching {
            XposedBridge.hookAllInterceptors(featureClass, "isBreenoAsVoiceAssistant") { false }
            log("Disabled the cached Breeno power-button assistant route in SystemUI")
        }.onFailure {
            installedHooks.remove(key)
            log("Failed to disable the Breeno power-button assistant route in SystemUI", it)
        }
    }
    private fun hookNativeAssistantSystemUiGate(classLoader: ClassLoader) {
        val assistManagerClass = XposedHelpers.findClassIfExists(
            "com.android.systemui.assist.AssistManager",
            classLoader,
        )
        if (assistManagerClass != null) {
            val key = "systemui:native-assistant-route-scope"
            if (installedHooks.add(key)) {
                runCatching {
                    val activityManager = XposedHelpers.findField(assistManagerClass, "mActivityManager")
                    require(ActivityManager::class.java.isAssignableFrom(activityManager.type))
                    // C17 compiles the body into startAssist$1; C16 keeps it in startAssist.
                    val startAssistMethod = if (assistManagerClass.declaredMethods.any { it.name == "startAssist\$1" }) {
                        "startAssist\$1"
                    } else {
                        "startAssist"
                    }
                    XposedBridge.hookAllInterceptors(assistManagerClass, startAssistMethod) { chain ->
                        val firstArg = chain.args.firstOrNull()
                        val enabled = isEnabledNativeInvocation(firstArg)
                        val frames = nativeAssistantRouteFrames.get()
                            ?: ArrayDeque<Boolean>().also(nativeAssistantRouteFrames::set)
                        // A disabled inner call still runs within an enabled outer route.
                        frames.addLast(enabled || frames.peekLast() == true)
                        try {
                            if (enabled && firstArg is Bundle) {
                                val type = firstArg.getInt("invocation_type", 0)
                                if (type == INVOCATION_TYPE_CIRCLE_TO_SEARCH ||
                                    type == INVOCATION_TYPE_CIRCLE_TO_SEARCH_ALTERNATE) {
                                    if (type == INVOCATION_TYPE_CIRCLE_TO_SEARCH &&
                                        NativeCircleStart.usesDomesticBridge && NativeCircleStart.isGestureNavigation()) {
                                        val context = systemContext ?: findSystemContext()
                                        // The launcher already completed its animation for this entry.
                                        if (context == null || !NativeCircleStart.permitsNow(context) || triggerCircleToSearchC17()) {
                                            return@hookAllInterceptors null
                                        }
                                    } else {
                                        val manager = chain.thisObject
                                        val activity = manager?.let { activityManager.get(it) as? ActivityManager }
                                        // Route every circle request before the assistant picker/metrics path.
                                        // Keep native recognition, animation and lock-task restrictions intact.
                                        if (activity != null && activity.lockTaskModeState == 0 && triggerCircleToSearchC17()) {
                                            return@hookAllInterceptors null
                                        }
                                    }
                                }
                            }
                            chain.proceed()
                        } finally {
                            frames.pollLast()
                            if (frames.isEmpty()) nativeAssistantRouteFrames.remove()
                        }
                    }
                    log("Hooked the ColorOS 17 SystemUI native assistant route")
                }.onFailure {
                    installedHooks.remove(key)
                    log("Failed to scope the ColorOS 17 native assistant route", it)
                }
            }
        }

        val featureClass = XposedHelpers.findClassIfExists(
            "com.oplusos.systemui.common.feature.FeatureOption",
            classLoader,
        ) ?: return
        val key = "systemui:native-assistant-exp-gate"
        if (!installedHooks.add(key)) return
        runCatching {
            val methods = featureClass.declaredMethods.filter { it.name == "isExpRegion" }
            check(methods.isNotEmpty()) { "FeatureOption#isExpRegion not found" }
            XposedBridge.atomic {
                methods.forEach { method ->
                    XposedBridge.hookInterceptor(method) { chain ->
                        if (nativeAssistantRouteFrames.get()?.peekLast() == true || (quickEntryExpDepth.get() ?: 0) > 0) true
                        else chain.proceed()
                    }
                }
            }
        }.onFailure {
            installedHooks.remove(key)
            log("Failed to pass the ColorOS 17 assistant region gate", it)
        }
    }
    private fun isEnabledNativeInvocation(argument: Any?): Boolean {
        val invocationType = (argument as? Bundle)?.getInt("invocation_type", 0) ?: return false
        val context = systemContext ?: findSystemContext()
        return when (invocationType) {
            INVOCATION_TYPE_POWER_BUTTON_LONG_PRESS ->
                    isPowerAssistantEnabled(context)

            INVOCATION_TYPE_GESTURE_CORNER_ASSISTANT ->
                FeatureConfig.enabled(FeaturePolicy.NAVIGATION) &&
                    isGestureCornerAssistantEnabled(context)

            INVOCATION_TYPE_CIRCLE_TO_SEARCH,
            INVOCATION_TYPE_CIRCLE_TO_SEARCH_ALTERNATE,
            -> FeatureConfig.enabled(FeaturePolicy.NAVIGATION) &&
                isGestureCircleToSearchEnabled(context)

            else -> false
        }
    }
    private fun hookNativeCircleSystemUi(classLoader: ClassLoader) {
        NativeCircleStart.install(classLoader)
        if (!NativeCircleStart.usesDomesticBridge) return
        VisibleCircleGestureHooks.install(classLoader) {
            triggerCircleToSearchC17()
        }
        val customizeClass = XposedHelpers.findClassIfExists(
            "com.oplusos.systemui.common.feature.CustomizeFeatureOption",
            classLoader,
        )
        val featureClass = XposedHelpers.findClassIfExists(
            "com.oplusos.systemui.common.feature.FeatureOption",
            classLoader,
        )
        val circleField = customizeClass?.let { resolveStaticBooleanField(it, "sIsSupportCircleToSearch") }
        if (circleField != null) {
            runCatching { circleField.setBoolean(null, true) }
        }
        if (featureClass != null && circleField != null) {
            val key = "systemui:native-circle-feature-option"
            if (installedHooks.add(key)) {
                runCatching {
                    XposedBridge.hookAllInterceptors(featureClass, "init") { chain ->
                        chain.proceed().also {
                            if (FeatureConfig.enabled(FeaturePolicy.NAVIGATION)) {
                                runCatching { circleField.setBoolean(null, true) }
                            }
                        }
                    }
                }.onFailure {
                    installedHooks.remove(key)
                    log("Failed to keep native Circle to Search enabled", it)
                }
            }
        }

        // Suppress domestic actions when the independent listener owns the long press.
        // Otherwise retain both native business callbacks as contextual-search fallbacks;
        // C17 selects between them using the OCR compatibility metadata.
        listOf(
            "com.oplus.systemui.navigationbar.gesture.otherbusiness.SpeedChassistMainBusiness",
            "com.oplus.systemui.navigationbar.ocrscreen.OplusOcrScreenBusiness",
        ).forEach { className ->
            val businessClass = XposedHelpers.findClassIfExists(className, classLoader)
                ?: return@forEach
            hookNativeCircleSystemUiBusiness(businessClass)
        }
        XposedHelpers.findClassIfExists(
            "com.oplus.systemui.navigationbar.ocrscreen.OplusOcrScreenServiceHandler",
            classLoader,
        )?.let(::hookNativeCircleOcrServiceHandler)
        XposedHelpers.findClassIfExists(
            "com.oplus.systemui.navigationbar.utils.NavBarUtils",
            classLoader,
        )?.let(::hookNativeCircleSideGestureBarHide)
    }
    /** C16 also drives Breeno OCR from the service handler; keep it from running alongside Circle to Search. */
    private fun hookNativeCircleOcrServiceHandler(handlerClass: Class<*>) {
        val key = "systemui:native-circle-ocr-handler:${handlerClass.name}"
        if (!installedHooks.add(key)) return
        fun suppress(chain: XposedInterface.Chain): Context? {
            if (!FeatureConfig.enabled(FeaturePolicy.NAVIGATION)) return null
            val context = systemContext ?: findContext(chain.thisObject) ?: findSystemContext() ?: return null
            return if (isGestureCircleToSearchEnabled(context) && NativeCircleStart.isGestureNavigation()) context else null
        }
        runCatching {
            XposedBridge.atomic {
                for (name in listOf("onPreLongPress", "handleLongPressAction")) {
                    if (handlerClass.declaredMethods.none { it.name == name }) continue
                    XposedBridge.hookAllInterceptors(handlerClass, name) { chain ->
                        if (suppress(chain) == null) chain.proceed() else null
                    }
                }
                if (handlerClass.declaredMethods.any { it.name == "onLongPressed" }) {
                    XposedBridge.hookAllInterceptors(handlerClass, "onLongPressed") { chain ->
                        val context = suppress(chain) ?: return@hookAllInterceptors chain.proceed()
                        if (!VisibleCircleGestureHooks.isRegistered()) {
                            val now = SystemClock.uptimeMillis()
                            // The business callback may already have launched this press.
                            if (now - lastOcrCircleTriggerUptimeMs >= 800L) {
                                lastOcrCircleTriggerUptimeMs = now
                                NativeCircleStart.afterRecents(context, {
                                    FeatureConfig.enabled(FeaturePolicy.NAVIGATION) && isGestureCircleToSearchEnabled(context)
                                }) { triggerCircleToSearchC17() }
                            }
                        }
                        null
                    }
                }
            }
            log("Hooked C16 gesture-bar OCR handler: ${handlerClass.name}")
        }.onFailure {
            installedHooks.remove(key)
            log("Failed to hook C16 gesture-bar OCR handler: ${handlerClass.name}", it)
        }
    }
    /** With the gesture bar hidden, C16's SideGestureDetector ignores long presses; report it visible to the detector only. */
    private fun hookNativeCircleSideGestureBarHide(navBarUtilsClass: Class<*>) {
        val key = "systemui:native-circle-side-gesture-hide:${navBarUtilsClass.name}"
        if (!installedHooks.add(key)) return
        runCatching {
            XposedBridge.hookAllInterceptors(navBarUtilsClass, "isSideGestureBarHide") { chain ->
                if (!FeatureConfig.enabled(FeaturePolicy.NAVIGATION)) return@hookAllInterceptors chain.proceed()
                val context = systemContext ?: findSystemContext() ?: return@hookAllInterceptors chain.proceed()
                if (!isGestureCircleToSearchEnabled(context) || !NativeCircleStart.isGestureNavigation())
                    return@hookAllInterceptors chain.proceed()
                val frames = Throwable().stackTrace
                val fromDetector = frames.take(8).any { it.className.contains("SideGestureDetector") }
                if (fromDetector) false else chain.proceed()
            }
            log("Hooked C16 NavBarUtils#isSideGestureBarHide for SideGestureDetector")
        }.onFailure {
            installedHooks.remove(key)
            log("Failed to hook NavBarUtils#isSideGestureBarHide", it)
        }
    }
    private fun hookNativeCircleSystemUiBusiness(
        businessClass: Class<*>,
    ) {
        val key = "systemui:native-circle-business:${businessClass.name}"
        if (!installedHooks.add(key)) return
        runCatching {
            XposedBridge.hookAllInterceptors(businessClass, "onLongPressed") { chain ->
                if (!FeatureConfig.enabled(FeaturePolicy.NAVIGATION)) return@hookAllInterceptors chain.proceed()
                val context = systemContext ?: findContext(chain.thisObject) ?: return@hookAllInterceptors chain.proceed()
                if (!isGestureCircleToSearchEnabled(context) || !NativeCircleStart.isGestureNavigation())
                    return@hookAllInterceptors chain.proceed()
                if (!VisibleCircleGestureHooks.isRegistered()) {
                    // Otherwise retain native business callback timing; independent listener suppresses domestic actions.
                    NativeCircleStart.afterRecents(context, {
                        FeatureConfig.enabled(FeaturePolicy.NAVIGATION) && isGestureCircleToSearchEnabled(context)
                    }) { triggerCircleToSearchC17() }
                }
                null
            }
            log("Hooked C17 gesture-bar recognition: ${businessClass.name}")
        }.onFailure {
            installedHooks.remove(key)
            log("Failed to hook C17 gesture-bar recognition: ${businessClass.name}", it)
        }
    }
    private fun hookSystemUiAttachRetry() {
        val key = "systemui:application-attach"
        if (!installedHooks.add(key)) return
        runCatching {
            val handleRef = java.util.concurrent.atomic.AtomicReference<XposedInterface.HookHandle?>()
            val retired = java.util.concurrent.atomic.AtomicBoolean(false)
            val attach = Application::class.java.getDeclaredMethod("attach", Context::class.java)
            val installed = XposedBridge.hookInterceptor(attach) { chain ->
                val result = chain.proceed()
                val context = chain.getArg(0) as? Context ?: return@hookInterceptor result
                if (context.packageName != SYSTEM_UI_PACKAGE) return@hookInterceptor result
                if (systemContext == null) {
                    systemContext = context.applicationContext ?: context
                }
                sequenceOf(
                    context.classLoader,
                    chain.thisObject?.javaClass?.classLoader,
                    Thread.currentThread().contextClassLoader,
                ).filterNotNull().distinct().forEach { classLoader ->
                    hookSystemUiExperimentalRoutes(classLoader)
                }
                retired.set(true)
                handleRef.getAndSet(null)?.let { runCatching { it.unhook() } }
                result
            }
            handleRef.set(installed)
            if (retired.get()) {
                handleRef.getAndSet(null)?.let { runCatching { it.unhook() } }
            }
        }.onFailure {
            installedHooks.remove(key)
            log("Failed to install SystemUI assistant retry", it)
        }
    }
    internal inline fun <T> withExpRegion(enabled: Boolean, block: () -> T): T {
        if (!enabled) return block()
        val depth = (quickEntryExpDepth.get() ?: 0) + 1
        quickEntryExpDepth.set(depth)
        return try {
            block()
        } finally {
            if (depth == 1) quickEntryExpDepth.remove() else quickEntryExpDepth.set(depth - 1)
        }
    }

    private val nativeAssistantRouteFrames = ThreadLocal<ArrayDeque<Boolean>>()
    private val quickEntryExpDepth = ThreadLocal<Int>()
    @Volatile private var lastOcrCircleTriggerUptimeMs = 0L
}
