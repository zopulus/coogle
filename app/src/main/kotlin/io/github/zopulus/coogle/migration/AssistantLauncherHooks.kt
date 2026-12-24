// Derived from MiToverG422/ONextBox, commit 1ce6ad3559c9c6ba33f8d8179b1ede55198961e2. GPL-3.0. See LICENSE and NOTICE.txt.
package io.github.zopulus.coogle.migration

import android.annotation.SuppressLint
import android.content.Context
import android.database.ContentObserver
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import io.github.zopulus.coogle.FeatureConfig
import io.github.zopulus.coogle.FeaturePolicy
import io.github.zopulus.coogle.migration.compat.ModernHookBridge as XposedBridge
import io.github.zopulus.coogle.migration.compat.ModernReflect as XposedHelpers
import io.github.zopulus.coogle.migration.AssistantFeatureHooks.hookContextualSearchSystemFeature
import io.github.zopulus.coogle.migration.AssistantRuntime.LAUNCHER_PACKAGE
import io.github.zopulus.coogle.migration.AssistantRuntime.findContext
import io.github.zopulus.coogle.migration.AssistantRuntime.resolveDefaultAssistant
import io.github.zopulus.coogle.migration.AssistantRuntime.isGestureCornerAssistantEnabled
import io.github.zopulus.coogle.migration.AssistantRuntime.log
import io.github.zopulus.coogle.migration.AssistantRuntime.installedHooks

@SuppressLint("StaticFieldLeak")
internal object AssistantLauncherHooks {
    /** Launcher gesture-bar assistant routing. */
    fun hookLauncher(classLoader: ClassLoader) {
        if (!FeatureConfig.enabled(FeaturePolicy.NAVIGATION)) return
        hookContextualSearchSystemFeature(LAUNCHER_PACKAGE, classLoader)
        hookLauncherAssistantAvailability(classLoader)
        // C16 (Android 16) launchers still gate the corner assistant on the AOSP flag mask.
        if (Build.VERSION.SDK_INT < 37) hookLauncherAssistantGestureFlags(classLoader)
    }
    private fun hookLauncherAssistantGestureFlags(classLoader: ClassLoader) {
        val contractClass = XposedHelpers.findClassIfExists(
            "com.android.systemui.shared.system.QuickStepContract",
            classLoader,
        ) ?: return
        val key = "launcher:assistant-gesture-disabled:${contractClass.name}"
        if (!installedHooks.add(key)) return
        runCatching {
            val method = XposedHelpers.findMethodExact(contractClass, "isAssistantGestureDisabled", arrayOf(java.lang.Long.TYPE))
            XposedBridge.hookInterceptor(method) { chain ->
                if (!FeatureConfig.enabled(FeaturePolicy.NAVIGATION)) return@hookInterceptor chain.proceed()
                var flags = (chain.getArg(0) as Long) and (128L or 1024L).inv()
                if ((flags and 131072L) != 0L) flags = flags and 2L.inv()
                (flags and (1L or 2L or 8L or 2048L)) != 0L ||
                    ((flags and 4L) != 0L && (flags and 64L) == 0L)
            }
            log("Hooked C16 QuickStepContract#isAssistantGestureDisabled")
        }.onFailure {
            installedHooks.remove(key)
            log("Failed to hook QuickStepContract#isAssistantGestureDisabled", it)
        }
    }
    /** Assistant availability reporting. */
    @Volatile private var availabilityCallback: (() -> Unit)? = null
    @Volatile private var availabilityContext: Context? = null
    private var availabilityObserver: ContentObserver? = null

    @Synchronized
    private fun observeCornerAvailability(context: Context, receiver: Any, method: Method, longPressAvailable: Boolean) {
        val appContext = context.applicationContext ?: context
        availabilityCallback = {
            // Reuse the native binder callback; it schedules the device-state update on the launcher thread.
            method.invoke(receiver, false, longPressAvailable)
        }
        if (availabilityObserver != null) return
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                runCatching { availabilityCallback?.invoke() }.onFailure {
                    log("Failed to refresh launcher corner-assistant availability", it)
                }
            }
        }
        appContext.contentResolver.registerContentObserver(
            Settings.Secure.getUriFor("circle_to_search_corner_assist_enable_navi"), false, observer)
        availabilityObserver = observer
    }

    private fun findCallbacks(service: Class<*>): List<Method> {
        val candidates = LinkedHashSet<Class<*>>()
        candidates += service
        candidates += service.declaredClasses
        // Recent launchers move the Binder proxy out of the service's nested classes.
        for (field in service.declaredFields) {
            if (!Modifier.isStatic(field.modifiers)) candidates += field.type
        }
        return buildList {
            for (candidate in candidates) {
                for (method in candidate.declaredMethods) {
                    if (method.name == "onAssistantAvailable" &&
                        method.returnType == Void.TYPE &&
                        !Modifier.isStatic(method.modifiers) &&
                        !Modifier.isAbstract(method.modifiers) &&
                        !Modifier.isNative(method.modifiers) &&
                        method.parameterTypes.contentEquals(arrayOf( java.lang.Boolean.TYPE, java.lang.Boolean.TYPE ))
                    ) add(method)
                }
            }
        }
    }

    private fun hookLauncherAssistantAvailability(classLoader: ClassLoader) {
        val serviceClass = XposedHelpers.findClassIfExists(
            "com.android.quickstep.TouchInteractionService",
            classLoader,
        ) ?: return
        findCallbacks(serviceClass)
            .forEach { method ->
                val key = "launcher:assistant-available:${method.toGenericString()}"
                if (!installedHooks.add(key)) return@forEach
                runCatching {
                    XposedBridge.hookInterceptor(method) { chain ->
                        if (!FeatureConfig.enabled(FeaturePolicy.NAVIGATION)) return@hookInterceptor chain.proceed()
                        val receiver = chain.thisObject ?: return@hookInterceptor chain.proceed()
                        val context = availabilityContext ?: findContext(receiver) ?: return@hookInterceptor chain.proceed()
                        availabilityContext = context.applicationContext ?: context
                        val longPressAvailable = chain.getArg(1) as Boolean
                        val cornerAvailable = isGestureCornerAssistantEnabled(context) &&
                            resolveDefaultAssistant(context) != null
                        observeCornerAvailability(context, receiver, method, longPressAvailable)
                        chain.proceed(arrayOf(cornerAvailable, longPressAvailable))
                    }
                    log("Restored the C17 launcher corner-assistant availability signal")
                }.onFailure {
                    installedHooks.remove(key)
                    log("Failed to restore launcher assistant availability", it)
                }
            }
    }
}
