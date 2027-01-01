// Derived from MiToverG422/ONextBox, commit 1ce6ad3559c9c6ba33f8d8179b1ede55198961e2. GPL-3.0. See LICENSE and NOTICE.txt.
package io.github.zopulus.coogle.migration

import android.content.Context
import android.os.Binder
import android.os.IBinder
import android.os.Process
import io.github.zopulus.coogle.FeatureConfig
import io.github.zopulus.coogle.FeaturePolicy
import io.github.zopulus.coogle.migration.AssistantFeatureHooks.hookContextualSearchSystemFeature
import io.github.zopulus.coogle.migration.AssistantRuntime.GOOGLE_APP_PACKAGE
import io.github.zopulus.coogle.migration.AssistantRuntime.SYSTEM_PACKAGE
import io.github.zopulus.coogle.migration.AssistantRuntime.SYSTEM_UI_PACKAGE
import io.github.zopulus.coogle.migration.AssistantRuntime.findSystemContext
import io.github.zopulus.coogle.migration.AssistantRuntime.installedHooks
import io.github.zopulus.coogle.migration.AssistantRuntime.log
import io.github.zopulus.coogle.migration.AssistantRuntime.systemContext
import io.github.zopulus.coogle.migration.compat.ModernHookBridge as XposedBridge
import io.github.zopulus.coogle.migration.compat.ModernReflect as XposedHelpers
import java.lang.reflect.Method
import java.lang.reflect.Modifier

internal object ContextualSearchHooks {
    fun hookContextualSearch(classLoader: ClassLoader) {
        hookContextualSearchSystemFeature(SYSTEM_PACKAGE, classLoader)
        if (contextualSearchConfigId == null) {
            contextualSearchConfigId = findContextualSearchConfigId(classLoader)
        }

        XposedHelpers.findClassIfExists("com.android.server.SystemServer", classLoader)?.let { cls ->
            val key = "$SYSTEM_PACKAGE:contextual-search-config:${cls.name}"
            if (!installedHooks.add(key)) return@let
            runCatching {
                val method = XposedHelpers.findMethodExact(
                    cls,
                    "deviceHasConfigString",
                    arrayOf(Context::class.java, Integer.TYPE),
                )
                XposedBridge.hookInterceptor(method) { chain ->
                    if (isCircleFeatureEnabled() && chain.getArg(1) == contextualSearchConfigId) {
                        true
                    } else {
                        chain.proceed()
                    }
                }
            }.onFailure {
                installedHooks.remove(key)
                log("Failed to hook contextual search config check", it)
            }
        }

        XposedHelpers.findClassIfExists(
            "com.android.server.contextualsearch.ContextualSearchManagerService",
            classLoader,
        )?.let { cls ->
            hookContextualSearchService(cls)
            cls.declaredClasses.forEach(::hookContextualSearchService)
        }

        hookMediaProjectionRecordingOverlay(classLoader)
    }

    private fun hookMediaProjectionRecordingOverlay(classLoader: ClassLoader) {
        val cls = XposedHelpers.findClassIfExists(
            "com.android.server.media.projection.MediaProjectionManagerService\$MediaProjection",
            classLoader,
        ) ?: return
        val key = "$SYSTEM_PACKAGE:contextual-recording-overlay:${cls.name}"
        if (!installedHooks.add(key)) return
        runCatching {
            val method = XposedHelpers.findMethodExact(
                cls,
                "setRecordingOverlay",
                arrayOf(java.lang.Boolean.TYPE),
            )
            val packageNameField = XposedHelpers.findField(cls, "packageName").also {
                require(it.type == String::class.java)
            }
            val isRecordingOverlayField = XposedHelpers.findField(cls, "mIsRecordingOverlay").also {
                require(it.type == java.lang.Boolean.TYPE)
            }
            val recordingOverlayFlagMethod = resolveRecordingOverlayFlagMethod(classLoader)
            XposedBridge.hookInterceptor(method) { chain ->
                val result = chain.proceed()
                if (isCircleFeatureEnabled() && isRecordingOverlayFlagEnabled(recordingOverlayFlagMethod)) {
                    val projection = chain.thisObject
                    if (projection != null && packageNameField.get(projection) == GOOGLE_APP_PACKAGE) {
                        isRecordingOverlayField.setBoolean(projection, chain.getArg(0) as Boolean)
                    }
                }
                result
            }
        }.onFailure {
            installedHooks.remove(key)
            log("Failed to hook MediaProjection recording overlay", it)
        }
    }

    private fun resolveRecordingOverlayFlagMethod(classLoader: ClassLoader): Method? {
        return sequenceOf(
            "com.android.internal.hidden_from_bootclasspath.com.android.media.projection.flags.Flags",
            "com.android.media.projection.flags.Flags",
        ).firstNotNullOfOrNull { className ->
            val flagsClass = XposedHelpers.findClassIfExists(className, classLoader) ?: return@firstNotNullOfOrNull null
            runCatching {
                flagsClass.getDeclaredMethod("recordingOverlay").takeIf {
                    Modifier.isStatic(it.modifiers) && it.returnType == java.lang.Boolean.TYPE
                }?.apply { isAccessible = true }
            }.getOrNull()
        }
    }

    private fun isRecordingOverlayFlagEnabled(flagMethod: Method?): Boolean {
        flagMethod ?: return false
        return runCatching { flagMethod.invoke(null) == true }.getOrDefault(false)
    }

    private fun hookContextualSearchService(cls: Class<*>) {
        val key = "contextual:${cls.name}"
        if (!installedHooks.add(key)) return
        runCatching {
            XposedBridge.atomic {
                cls.declaredMethods
                    .filter { it.name == "getContextualSearchPackageName" }
                    .forEach { method ->
                        XposedBridge.hookInterceptor(method) { chain ->
                            if (isCircleFeatureEnabled()) GOOGLE_APP_PACKAGE else chain.proceed()
                        }
                    }
                cls.declaredMethods
                    .filter { it.name == "enforcePermission" }
                    .forEach { method ->
                        XposedBridge.hookInterceptor(method) { chain ->
                            if (isCircleFeatureEnabled() && isTrustedContextualSearchCaller()) {
                                null
                            } else {
                                chain.proceed()
                            }
                        }
                    }
                cls.declaredMethods
                    .filter { it.name == "startContextualSearch" }
                    .forEach { method ->
                        XposedBridge.hookInterceptor(method) { chain ->
                            if (!isCircleFeatureEnabled() || !isTrustedContextualSearchCaller()) {
                                return@hookInterceptor chain.proceed()
                            }
                            val token = Binder.clearCallingIdentity()
                            try {
                                chain.proceed()
                            } finally {
                                Binder.restoreCallingIdentity(token)
                            }
                        }
                    }
            }
        }.onFailure {
            installedHooks.remove(key)
            log("Failed to hook contextual search service ${cls.name}", it)
        }
    }

    fun triggerCircleToSearchC17(): Boolean {
        val token = Binder.clearCallingIdentity()
        return runCatching {
            val api = contextualSearchApi
            // Cache only reflection members. Always resolve the current service Binder.
            val binder = api.getService.invoke(null, "contextual_search") as? IBinder ?: return@runCatching false
            val service = api.asInterface.invoke(null, binder)
                ?: return@runCatching false
            // Entrypoint 1 = ENTRYPOINT_LONG_PRESS_NAV_HANDLE. C17 adds a ContextualSearchConfig
            // argument (null selects DEFAULT_CONFIG); C16 (Android 16) only takes the entrypoint.
            if (api.usesConfigArg) api.start.invoke(service, 1, null) else api.start.invoke(service, 1)
            true
        }.onFailure {
            log("Failed to trigger Circle to Search through the contextual search API", it)
        }.also {
            Binder.restoreCallingIdentity(token)
        }.getOrDefault(false)
    }

    private class ContextualSearchApi {
        val getService = Class.forName("android.os.ServiceManager").getMethod("getService", String::class.java)
        val asInterface = Class.forName("android.app.contextualsearch.IContextualSearchManager\$Stub")
            .getMethod("asInterface", IBinder::class.java)
        private val configClass = runCatching {
            Class.forName("android.app.contextualsearch.ContextualSearchConfig")
        }.getOrNull()
        val usesConfigArg = configClass != null
        private val manager = Class.forName("android.app.contextualsearch.IContextualSearchManager")
        val start = if (configClass != null) {
            manager.getMethod("startContextualSearch", Int::class.javaPrimitiveType, configClass)
        } else {
            manager.getMethod("startContextualSearch", Int::class.javaPrimitiveType)
        }
    }

    // A failed lazy initialization remains retryable when framework classes become available.
    private val contextualSearchApi by lazy { ContextualSearchApi() }

    private fun findContextualSearchConfigId(classLoader: ClassLoader): Int? {
        return runCatching {
            val cls = XposedHelpers.findClass("com.android.internal.R\$string", classLoader)
            XposedHelpers.findField(cls, "config_defaultContextualSearchPackageName").getInt(null)
        }.getOrNull()
    }

    private fun isCircleFeatureEnabled(): Boolean {
        return FeatureConfig.enabled(FeaturePolicy.NAVIGATION)
    }

    private fun isTrustedContextualSearchCaller(): Boolean {
        val uid = Binder.getCallingUid()
        if (uid == Process.SYSTEM_UID) return true
        val cached = trustedSysUiUid
        if (cached > 0) return uid == cached
        return runCatching {
            val context = systemContext ?: findSystemContext() ?: return@runCatching false
            val sysUiUid = context.packageManager.getApplicationInfo(SYSTEM_UI_PACKAGE, 0).uid
            if (sysUiUid > 0) trustedSysUiUid = sysUiUid
            uid == sysUiUid
        }.getOrDefault(false)
    }

    @Volatile
    private var contextualSearchConfigId: Int? = null
    @Volatile
    private var trustedSysUiUid: Int = -1
}
