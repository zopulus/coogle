// Derived from MiToverG422/ONextBox, commit 1ce6ad3559c9c6ba33f8d8179b1ede55198961e2. GPL-3.0. See LICENSE and NOTICE.txt.
package io.github.zopulus.coogle.migration

import android.content.AttributionSource
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.os.Process
import android.os.SystemClock
import io.github.libxposed.api.XposedInterface
import io.github.zopulus.coogle.FeatureConfig
import io.github.zopulus.coogle.FeaturePolicy
import io.github.zopulus.coogle.migration.AssistantRuntime.GOOGLE_APP_PACKAGE
import io.github.zopulus.coogle.migration.compat.ModernHookBridge
import io.github.zopulus.coogle.migration.compat.ModernReflect
import java.lang.reflect.Field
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
        "com.android.server.pm.permission.PermissionManagerService\$PermissionCheckerService",
    )
    private const val UID_CACHE_TTL_MS = 5_000L
    private data class CachedUidResult(val isGoogle: Boolean, val expiresAtMs: Long)

    private val installedClasses = ConcurrentHashMap.newKeySet<String>()
    private val googleUidCache = ConcurrentHashMap<Int, CachedUidResult>()
    private val packageNameExtractors = ConcurrentHashMap<Class<*>, (Any) -> String?>()
    private val loggedFirstPackageBypass = AtomicBoolean(false)
    private val loggedFirstUidBypass = AtomicBoolean(false)
    private val loggedIdentityPresentation = AtomicBoolean(false)

    /** Called in system_server. The preference is intentionally latched until the next reboot. */
    fun hookSystemServer(classLoader: ClassLoader?) {
        if (!isEnabledAtProcessStart()) return

        var installedChecks = 0
        permissionManagerClasses.forEach { className ->
            val targetClass = ModernReflect.findClassIfExists(className, classLoader) ?: return@forEach
            val classKey = "${targetClass.name}@${System.identityHashCode(targetClass.classLoader)}"
            if (!installedClasses.add(classKey)) return@forEach

            targetClass.declaredMethods
                .asSequence()
                .filter(::isPermissionCheckMethod)
                .forEach { method ->
                    if (installPermissionCheckHook(method)) installedChecks++
                }
        }

        if (installedChecks > 0) {
            HookLog.i(
                TAG,
                "Installed $installedChecks precise hotword permission checks; " +
                    "MANAGE_ASSISTANT_AUDIO remains blocked",
            )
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

    private fun isPermissionCheckMethod(method: Method): Boolean {
        if (method.returnType != Int::class.javaPrimitiveType) return false
        if (method.name != "checkPermission" && method.name != "checkUidPermission") return false
        return method.parameterTypes.any { it == String::class.java }
    }

    private fun installPermissionCheckHook(method: Method): Boolean {
        val paramTypes = method.parameterTypes
        val stringIndices = paramTypes.indices.filter { paramTypes[it] == String::class.java }.toIntArray()
        val intIndices = paramTypes.indices.filter {
            paramTypes[it] == Int::class.javaPrimitiveType || paramTypes[it] == Int::class.javaObjectType
        }.toIntArray()
        val objIndices = paramTypes.indices.filter {
            val type = paramTypes[it]
            !type.isPrimitive && type != String::class.java && type != Int::class.javaObjectType
        }.toIntArray()
        return runCatching {
            ModernHookBridge.hookInterceptor(method) { chain ->
                val permission = try {
                    permissionToBypass(chain, stringIndices, objIndices, intIndices)
                } catch (error: Throwable) {
                    HookLog.w(TAG, "Hotword permission callback failed", error)
                    null
                }
                if (permission != null) PERMISSION_GRANTED else chain.proceed()
            }
            true
        }.onFailure {
            HookLog.w(TAG, "Failed to hook ${method.declaringClass.name}#${method.name}", it)
        }.getOrDefault(false)
    }

    private fun permissionToBypass(
        chain: XposedInterface.Chain,
        stringIndices: IntArray,
        objIndices: IntArray,
        intIndices: IntArray,
    ): String? {
        var permission: String? = null
        for (index in stringIndices) {
            val argument = chain.getArg(index) as? String ?: continue
            if (argument in hotwordPermissions) {
                permission = argument
                break
            }
        }
        // Most system permission checks are unrelated; return without boxing primitive args or allocating a list.
        if (permission == null) return null
        for (index in stringIndices) {
            if (chain.getArg(index) == GOOGLE_APP_PACKAGE) {
                logFirstPackageBypass(permission)
                return permission
            }
        }
        for (index in objIndices) {
            val argument = chain.getArg(index) ?: continue
            val pkg = extractPackageName(argument) ?: continue
            if (pkg == GOOGLE_APP_PACKAGE) {
                logFirstPackageBypass(permission)
                return permission
            }
            return null
        }
        val owner = chain.thisObject
        for (index in intIndices) {
            val uid = chain.getArg(index) as? Int ?: continue
            if (isGoogleUid(uid, owner)) {
                logFirstUidBypass(permission)
                return permission
            }
        }
        return null
    }

    private fun logFirstPackageBypass(permission: String) {
        if (loggedFirstPackageBypass.compareAndSet(false, true)) {
            HookLog.i(TAG, "Active: allowed verified Google hotword check $permission")
        }
    }

    private fun logFirstUidBypass(permission: String) {
        if (loggedFirstUidBypass.compareAndSet(false, true)) {
            HookLog.i(TAG, "Active: allowed verified Google hotword UID check $permission")
        }
    }

    private fun isGoogleUid(uid: Int, owner: Any?): Boolean {
        if (uid <= 0 || uid % 100_000 < Process.FIRST_APPLICATION_UID) return false
        val now = SystemClock.elapsedRealtime()
        googleUidCache[uid]?.let { cached ->
            if (now < cached.expiresAtMs) return cached.isGoogle
        }
        // An unavailable boot-time context is unresolved, not a negative package lookup.
        val context = AssistantRuntime.systemContext
            ?: AssistantRuntime.findContext(owner)?.also {
                AssistantRuntime.systemContext = it.applicationContext ?: it
            }
            ?: return false
        val packages = context.packageManager.getPackagesForUid(uid) ?: return false
        val matched = packages.contains(GOOGLE_APP_PACKAGE)
        googleUidCache[uid] = CachedUidResult(matched, now + UID_CACHE_TTL_MS)
        return matched
    }

    private fun extractPackageName(value: Any): String? {
        if (value is AttributionSource) return value.packageName
        val extractor = packageNameExtractors.computeIfAbsent(value.javaClass, ::resolvePackageNameExtractor)
        return extractor(value)
    }

    private fun resolvePackageNameExtractor(cls: Class<*>): (Any) -> String? {
        var pkgField: Field? = null
        var current: Class<*>? = cls
        while (current != null && pkgField == null) {
            for (field in current.declaredFields) {
                if (field.name == "packageName" && field.type == String::class.java) {
                    if (runCatching { field.isAccessible = true }.isSuccess) pkgField = field
                    break
                }
            }
            current = current.superclass
        }
        var pkgMethod: Method? = null
        current = cls
        while (current != null && pkgMethod == null) {
            for (method in current.declaredMethods) {
                if (method.name == "getPackageName" && method.parameterCount == 0 && method.returnType == String::class.java) {
                    if (runCatching { method.isAccessible = true }.isSuccess) pkgMethod = method
                    break
                }
            }
            current = current.superclass
        }
        val fieldRef = pkgField
        val methodRef = pkgMethod
        if (fieldRef == null && methodRef == null) return { null }
        return { target ->
            (fieldRef?.let { runCatching { it.get(target) as? String }.getOrNull() })
                ?: (methodRef?.let { runCatching { it.invoke(target) as? String }.getOrNull() })
        }
    }

    private fun isEnabledAtProcessStart(): Boolean = runCatching {
        FeatureConfig.enabled(FeaturePolicy.HEY_GOOGLE)
    }.getOrDefault(false)
}
