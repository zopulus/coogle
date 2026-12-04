// Adapted from MiToverG422/ONextBox; GPL-3.0.
package io.github.zopulus.coogle.migration

import android.content.pm.FeatureInfo
import io.github.zopulus.coogle.FeatureConfig
import io.github.zopulus.coogle.FeaturePolicy
import io.github.zopulus.coogle.migration.compat.ModernHookBridge
import io.github.zopulus.coogle.migration.compat.ModernReflect
import java.lang.reflect.Array as ReflectArray

/** PackageManager view of CN-GMS feature declarations, without modifying system partitions. */
internal object GmsRegionRestrictionHooker {
    private const val TAG = "GmsRegion"
    private const val CLASS_SYSTEM_CONFIG = "com.android.server.SystemConfig"
    private const val CLASS_PACKAGE_MANAGER_SERVICE = "com.android.server.pm.PackageManagerService"
    private const val CLASS_IPACKAGE_MANAGER_IMPL =
        "com.android.server.pm.PackageManagerService\$IPackageManagerImpl"
    private const val METHOD_HAS_SYSTEM_FEATURE = "hasSystemFeature"
    private const val METHOD_GET_SYSTEM_AVAILABLE_FEATURES = "getSystemAvailableFeatures"
    private const val METHOD_GET_AVAILABLE_FEATURES = "getAvailableFeatures"

    /** Exact feature names removed by unlock-cn-gms; do not broaden this list. */
    private val blockedFeatures = setOf(
        "cn.google.services",
        "com.google.android.feature.services_updater",
    )

    fun hook(classLoader: ClassLoader?) {
        val enabledAtStart = runCatching {
            FeatureConfig.enabled(FeaturePolicy.GMS)
        }.getOrDefault(false)
        if (!enabledAtStart) return

        val hookedMethods = hookSystemConfig(classLoader) + hookPackageManager(classLoader)
        if (hookedMethods == 0) {
            HookLog.w(TAG, "No compatible PackageManager target found; CN-GMS bypass was not applied")
        } else {
            HookLog.i(TAG, "CN-GMS features masked through $hookedMethods system hook(s)")
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun hookSystemConfig(classLoader: ClassLoader?): Int {
        val targetClass = findClass(CLASS_SYSTEM_CONFIG, classLoader) ?: return 0
        return targetClass.declaredMethods
            .asSequence()
            .filter { method ->
                method.name == METHOD_GET_AVAILABLE_FEATURES && method.parameterCount == 0
            }
            .count { method ->
                runCatching {
                    ModernHookBridge.hookInterceptor(method) { chain ->
                        // SystemConfig normally returns an ArrayMap. Mutating that original map keeps
                        // the declared return type intact and lets PackageManager inherit the removal.
                        val result = chain.proceed()
                        (result as? MutableMap<Any?, Any?>)?.let { map -> blockedFeatures.forEach(map::remove) }
                        result
                    }
                }.isSuccess
            }
    }

    private fun hookPackageManager(classLoader: ClassLoader?): Int {
        return listOf(CLASS_PACKAGE_MANAGER_SERVICE, CLASS_IPACKAGE_MANAGER_IMPL)
            .sumOf { className ->
                val targetClass = findClass(className, classLoader) ?: return@sumOf 0
                hookHasSystemFeature(targetClass) + hookAvailableFeatures(targetClass)
            }
    }

    private fun hookHasSystemFeature(targetClass: Class<*>): Int {
        return targetClass.declaredMethods
            .asSequence()
            .filter { method ->
                method.name == METHOD_HAS_SYSTEM_FEATURE &&
                    method.parameterTypes.firstOrNull() == String::class.java &&
                    (method.returnType == Boolean::class.javaPrimitiveType ||
                        method.returnType == Boolean::class.javaObjectType)
            }
            .count { method ->
                runCatching {
                    ModernHookBridge.hookInterceptor(method) { chain ->
                        if (chain.getArg(0) in blockedFeatures) false else chain.proceed()
                    }
                }.isSuccess
            }
    }

    private fun hookAvailableFeatures(targetClass: Class<*>): Int {
        return targetClass.declaredMethods
            .asSequence()
            .filter { method ->
                method.name == METHOD_GET_SYSTEM_AVAILABLE_FEATURES && method.parameterCount == 0
            }
            .count { method ->
                runCatching {
                    ModernHookBridge.hookInterceptor(method) { chain ->
                        filterFeatureArray(chain.proceed())
                    }
                }.isSuccess
            }
    }

    private fun filterFeatureArray(value: Any?): Any? {
        if (value !is kotlin.Array<*>) return value
        if (value.none(::isBlockedFeature)) return value
        val retained = value.filterNot(::isBlockedFeature)

        val componentType = value.javaClass.componentType ?: return value
        val copy = ReflectArray.newInstance(componentType, retained.size)
        retained.forEachIndexed { index, feature -> ReflectArray.set(copy, index, feature) }
        return copy
    }

    private fun isBlockedFeature(value: Any?): Boolean =
        (value as? FeatureInfo)?.name in blockedFeatures

    private fun findClass(className: String, classLoader: ClassLoader?): Class<*>? =
        ModernReflect.findClassIfExists(className, classLoader)
            ?: ModernReflect.findClassIfExists(className, ClassLoader.getSystemClassLoader())
}
