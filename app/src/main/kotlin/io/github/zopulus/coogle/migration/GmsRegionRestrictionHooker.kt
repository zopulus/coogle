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
        AssistantFeatureHooks.maskCnGmsInSystemServer = true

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
        return AssistantFeatureHooks.SYSTEM_SERVER_PM_CLASSES
            .sumOf { className ->
                val targetClass = findClass(className, classLoader) ?: return@sumOf 0
                AssistantFeatureHooks.installSystemServerHasFeatureHooks(targetClass) +
                    hookAvailableFeatures(targetClass)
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
                        filterFeatures(chain.proceed())
                    }
                }.isSuccess
            }
    }

    private fun filterFeatures(value: Any?): Any? {
        if (value == null) return null
        if (value is kotlin.Array<*>) {
            if (value.none(::isBlockedFeature)) return value
            val retained = value.filterNot(::isBlockedFeature)
            val componentType = value.javaClass.componentType ?: return value
            val copy = ReflectArray.newInstance(componentType, retained.size)
            retained.forEachIndexed { index, feature -> ReflectArray.set(copy, index, feature) }
            return copy
        }
        if (value.javaClass.name == "android.content.pm.ParceledListSlice") {
            return runCatching {
                val list = ModernReflect.findMethodExact(value.javaClass, "getList", emptyArray())
                    .invoke(value) as? List<*> ?: return value
                if (list.none(::isBlockedFeature)) return value
                val retained = list.filterNot(::isBlockedFeature)
                value.javaClass.getConstructor(List::class.java).newInstance(retained)
            }.getOrDefault(value)
        }
        return value
    }

    private fun isBlockedFeature(value: Any?): Boolean =
        (value as? FeatureInfo)?.name in blockedFeatures

    private fun findClass(className: String, classLoader: ClassLoader?): Class<*>? =
        ModernReflect.findClassIfExists(className, classLoader)
            ?: ModernReflect.findClassIfExists(className, ClassLoader.getSystemClassLoader())
}
