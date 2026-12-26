// Derived from MiToverG422/ONextBox, commit 1ce6ad3559c9c6ba33f8d8179b1ede55198961e2. GPL-3.0. See LICENSE and NOTICE.txt.
package io.github.zopulus.coogle.migration

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.os.Binder
import android.os.Process
import android.os.UserHandle
import io.github.zopulus.coogle.FeatureConfig
import io.github.zopulus.coogle.FeaturePolicy
import io.github.zopulus.coogle.migration.AssistantRuntime.GOOGLE_APP_PACKAGE
import io.github.zopulus.coogle.migration.compat.ModernHookBridge
import io.github.zopulus.coogle.migration.compat.ModernReflect
import java.lang.reflect.Method
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/** Google hotword permission-check compatibility, without persistent grants or package changes, excluding MANAGE_ASSISTANT_AUDIO. */
internal object OkGoogleHotwordCompatibilityHooker {
    private const val TAG = "OkGoogle"
    private const val PERMISSION_GRANTED = 0

    private val hotwordPermissions = setOf(
        "android.permission.MANAGE_VOICE_KEYPHRASES",
        "android.permission.MANAGE_SOUND_TRIGGER",
        "android.permission.CAPTURE_AUDIO_HOTWORD",
        "android.permission.MANAGE_HOTWORD_DETECTION",
    )

    private val permissionManagerClasses = listOf(
        "com.android.server.pm.permission.PermissionManagerService",
        "com.android.server.pm.permission.PermissionManagerServiceImpl",
    )

    private val installedClasses = ConcurrentHashMap.newKeySet<String>()
    private val loggedFirstCheck = AtomicBoolean(false)
    private val loggedIdentityPresentation = AtomicBoolean(false)

    /** Called in system_server. The preference is intentionally latched until the next reboot. */
    fun hookSystemServer(classLoader: ClassLoader?) {
        if (!isEnabledAtProcessStart()) return

        var installedChecks = 0
        permissionManagerClasses.forEach { className ->
            val targetClass = ModernReflect.findClassIfExists(className, classLoader) ?: return@forEach
            val classKey = "${targetClass.name}@${System.identityHashCode(targetClass.classLoader)}"
            if (!installedClasses.add(classKey)) return@forEach

            for (method in targetClass.declaredMethods) {
                if (installPermissionCheckHook(method)) installedChecks++
            }
        }

        if (installedChecks > 0) {
            HookLog.i(TAG, "Installed $installedChecks hotword permission checks")
        } else {
            HookLog.w(TAG, "No supported permission-manager check was found")
        }
    }

    /** Google-process view of its own FLAG_SYSTEM bit, without changing package-manager state. */
    fun hookGoogleApp(classLoader: ClassLoader?) {
        if (!isEnabledAtProcessStart()) return

        val packageManagerClass = ModernReflect.findClassIfExists(
            "android.app.ApplicationPackageManager",
            classLoader,
        ) ?: return
        val classKey = "${packageManagerClass.name}@${System.identityHashCode(packageManagerClass.classLoader)}"
        if (!installedClasses.add(classKey)) return

        var installedChecks = 0
        packageManagerClass.declaredMethods
            .asSequence()
            .filter { method ->
                (method.name == "getApplicationInfo" || method.name == "getPackageInfo") &&
                    method.parameterTypes.firstOrNull() == String::class.java &&
                    (ApplicationInfo::class.java.isAssignableFrom(method.returnType) ||
                        PackageInfo::class.java.isAssignableFrom(method.returnType))
            }
            .forEach { method ->
                val installed = runCatching {
                    ModernHookBridge.hookInterceptor(method) { chain ->
                        val result = chain.proceed()
                        if (chain.getArg(0) != GOOGLE_APP_PACKAGE) return@hookInterceptor result
                        when (result) {
                            is ApplicationInfo -> result.flags = result.flags or ApplicationInfo.FLAG_SYSTEM
                            is PackageInfo -> result.applicationInfo?.let { info ->
                                info.flags = info.flags or ApplicationInfo.FLAG_SYSTEM
                            }
                            else -> return@hookInterceptor result
                        }
                        if (loggedIdentityPresentation.compareAndSet(false, true)) {
                            HookLog.i(TAG, "Presented system-app identity only to Google App self-check")
                        }
                        result
                    }
                }.onFailure {
                    HookLog.w(TAG, "Failed to install Google App identity compatibility", it)
                }.isSuccess
                if (installed) installedChecks++
            }

        if (installedChecks == 0) {
            HookLog.w(TAG, "Google App package-manager identity methods were not found")
        }
    }

    // Attribution and data-delivery checks must run through Android's full permission checker.
    // Only handle known package/UID query signatures. Never infer identity from other arguments.
    private fun installPermissionCheckHook(method: Method): Boolean {
        if (method.returnType != Integer.TYPE) return false
        val text = String::class.java
        val byUid = when (method.name) {
            "checkUidPermission" -> {
                val types = method.parameterTypes
                if (!types.contentEquals(arrayOf(Integer.TYPE, text, Integer.TYPE)) &&
                    !types.contentEquals(arrayOf(Integer.TYPE, text, text))) return false
                true
            }
            "checkPermission" -> {
                if (!method.parameterTypes.contentEquals(arrayOf(text, text, text, Integer.TYPE))) return false
                false
            }
            else -> return false
        }
        return runCatching {
            ModernHookBridge.hookInterceptor(method) { chain ->
                val permission = chain.getArg(1) as? String
                if (permission !in hotwordPermissions ||
                    (!byUid && chain.getArg(0) != GOOGLE_APP_PACKAGE)) return@hookInterceptor chain.proceed()
                val verified = try {
                    val target = chain.getArg(if (byUid) 0 else 3) as Int
                    verifiedGoogleQuery(target, byUid)
                } catch (error: Exception) {
                    HookLog.w(TAG, "Hotword identity unavailable", error)
                    false
                }
                if (!verified) return@hookInterceptor chain.proceed()
                if (loggedFirstCheck.compareAndSet(false, true)) {
                    HookLog.i(TAG, "Active: verified Google hotword query $permission")
                }
                PERMISSION_GRANTED
            }
        }.onFailure {
            HookLog.w(TAG, "Failed to hook ${method.declaringClass.name}#${method.name}", it)
        }.isSuccess
    }

    private fun verifiedGoogleQuery(target: Int, byUid: Boolean): Boolean {
        if (target < 0) return false
        val caller = Binder.getCallingUid()
        if (byUid && caller != Process.SYSTEM_UID && caller != target) return false
        val system = AssistantRuntime.findSystemContext() ?: return false
        val user = when {
            byUid -> UserHandle.getUserHandleForUid(target)
            target == 0 -> Process.myUserHandle()
            else -> UserHandle::class.java.getMethod("of", Integer.TYPE).invoke(null, target) as UserHandle
        }
        val context = if (user == Process.myUserHandle()) system else {
            Context::class.java.getMethod("createContextAsUser", UserHandle::class.java, Integer.TYPE)
                .invoke(system, user, 0) as Context
        }
        val pm = context.packageManager
        val app = try {
            pm.getApplicationInfo(GOOGLE_APP_PACKAGE, 0)
        } catch (_: android.content.pm.PackageManager.NameNotFoundException) {
            return false
        }
        if (!app.enabled || app.flags and ApplicationInfo.FLAG_SYSTEM == 0) return false
        if (UserHandle.getUserHandleForUid(app.uid) != user || (byUid && app.uid != target)) return false
        if (caller != Process.SYSTEM_UID && caller != app.uid) return false
        return pm.getPackagesForUid(app.uid)?.singleOrNull() == GOOGLE_APP_PACKAGE
    }

    private fun isEnabledAtProcessStart(): Boolean = runCatching {
        FeatureConfig.enabled(FeaturePolicy.HEY_GOOGLE)
    }.getOrDefault(false)
}
