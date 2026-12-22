// Derived from MiToverG422/ONextBox, commit 1ce6ad3559c9c6ba33f8d8179b1ede55198961e2. GPL-3.0. See LICENSE and NOTICE.txt.
package io.github.zopulus.coogle.migration

import io.github.zopulus.coogle.FeatureConfig
import io.github.zopulus.coogle.FeaturePolicy
import io.github.zopulus.coogle.migration.compat.ModernHookBridge as XposedBridge
import io.github.zopulus.coogle.migration.compat.ModernReflect as XposedHelpers
import io.github.zopulus.coogle.migration.AssistantRuntime.SYSTEM_PACKAGE
import io.github.zopulus.coogle.migration.AssistantRuntime.GOOGLE_ASSISTANT_APP_FEATURE
import io.github.zopulus.coogle.migration.AssistantRuntime.CONTEXTUAL_SEARCH_LIVE_TRANSLATE_FEATURE
import io.github.zopulus.coogle.migration.AssistantRuntime.CONTEXTUAL_SEARCH_SYSTEM_FEATURE
import io.github.zopulus.coogle.migration.AssistantRuntime.BREENO_SPEECH_FEATURE
import io.github.zopulus.coogle.migration.AssistantRuntime.log
import io.github.zopulus.coogle.migration.AssistantRuntime.installedHooks
import io.github.zopulus.coogle.migration.AssistantRuntime.markClassHooked
import io.github.zopulus.coogle.migration.AssistantRuntime.unmarkClassHooked
import java.lang.reflect.Field
import java.lang.reflect.Modifier

internal object AssistantFeatureHooks {
    internal val SYSTEM_SERVER_PM_CLASSES = listOf(
        "com.android.server.pm.PackageManagerService",
        "com.android.server.pm.IPackageManagerBase",
        "com.android.server.pm.PackageManagerService\$IPackageManagerImpl",
        "com.android.server.pm.ComputerEngine",
    )

    @Volatile
    var maskCnGmsInSystemServer: Boolean = false

    fun hookNativeAssistantFeatureRoute(packageName: String, classLoader: ClassLoader) {
        val classNames = listOf(
            "com.oplus.content.OplusFeatureConfigManager",
            "com.android.server.content.OplusFeatureConfigManagerService",
        )
        val group = "$packageName:native-assistant-feature"
        classNames.forEach { className ->
            val cls = XposedHelpers.findClassIfExists(className, classLoader) ?: return@forEach
            if (!markClassHooked(cls, group)) return@forEach
            runCatching {
                XposedBridge.atomic {
                    cls.declaredMethods
                        .filter { method ->
                            (method.name == "hasFeature" || method.name == "hasFeatureMap") &&
                                method.returnType == java.lang.Boolean.TYPE &&
                                method.parameterTypes.firstOrNull() == String::class.java
                        }
                        .forEach { method ->
                            XposedBridge.hookInterceptor(method) { chain ->
                                if (chain.getArg(0) == BREENO_SPEECH_FEATURE) false else chain.proceed()
                            }
                        }
                }
            }.onFailure {
                unmarkClassHooked(cls, group)
                log("Failed to override $BREENO_SPEECH_FEATURE in $className", it)
            }
        }
    }
    fun hookGoogleAssistantAppFeature(classLoader: ClassLoader) {
        val providerClass = XposedHelpers.findClassIfExists(
            "com.oplus.coreapp.appfeature.AppFeatureProviderUtils",
            classLoader,
        )
        if (providerClass != null && markClassHooked(providerClass, "systemui:native-assistant-app-feature")) {
            runCatching {
                XposedBridge.atomic {
                    providerClass.declaredMethods
                        .filter { method ->
                            method.returnType == java.lang.Boolean.TYPE &&
                                (method.name == "getBoolean" || method.name == "isFeatureSupport") &&
                                method.parameterTypes.any { it == String::class.java }
                        }
                        .forEach { method ->
                            val stringIndex = method.parameterTypes.indexOfFirst { it == String::class.java }
                            XposedBridge.hookInterceptor(method) { chain ->
                                if (chain.getArg(stringIndex) == GOOGLE_ASSISTANT_APP_FEATURE) true else chain.proceed()
                            }
                        }
                }
            }.onFailure {
                unmarkClassHooked(providerClass, "systemui:native-assistant-app-feature")
                log("Failed to override Google Assistant app feature", it)
            }
        }

        val optionClass = XposedHelpers.findClassIfExists(
            "com.oplusos.systemui.common.feature.QSFeatureOption",
            classLoader,
        ) ?: return
        val supportField = resolveStaticBooleanField(optionClass, "isGoogleAssistantSupport") ?: return
        runCatching { supportField.setBoolean(null, true) }
        val key = "systemui:native-assistant-option"
        if (!installedHooks.add(key)) return
        runCatching {
            XposedBridge.hookAllInterceptors(optionClass, "loadAppFeature") { chain ->
                chain.proceed().also { runCatching { supportField.setBoolean(null, true) } }
            }
        }.onFailure {
            installedHooks.remove(key)
            log("Failed to keep Google Assistant SystemUI option enabled", it)
        }
    }
    fun installSystemServerHasFeatureHooks(targetClass: Class<*>): Int {
        val group = "system:pms-has-system-feature"
        if (!markClassHooked(targetClass, group)) return 0
        var count = 0
        runCatching {
            XposedBridge.atomic {
                targetClass.declaredMethods
                    .filter { method ->
                        method.name == "hasSystemFeature" &&
                            !Modifier.isAbstract(method.modifiers) &&
                            method.parameterTypes.firstOrNull() == String::class.java &&
                            (method.parameterCount < 2 || method.parameterTypes[1] == Int::class.javaPrimitiveType) &&
                            (method.returnType == Boolean::class.javaPrimitiveType ||
                                method.returnType == Boolean::class.javaObjectType)
                    }
                    .forEach { method ->
                        val versioned = method.parameterCount >= 2
                        XposedBridge.hookInterceptor(method) { chain ->
                            val name = chain.getArg(0) as? String
                            when {
                                maskCnGmsInSystemServer &&
                                    (name == "cn.google.services" ||
                                        name == "com.google.android.feature.services_updater") -> false
                                isContextualSearchFeature(name) &&
                                    (!versioned || (chain.getArg(1) as? Int ?: 0) <= 0) &&
                                    FeatureConfig.enabled(FeaturePolicy.NAVIGATION) -> true
                                else -> chain.proceed()
                            }
                        }
                        count++
                    }
            }
        }.onFailure {
            unmarkClassHooked(targetClass, group)
            log("Failed to install PackageManager hasSystemFeature hooks in ${targetClass.name}", it)
            return 0
        }
        return count
    }
    fun hookContextualSearchSystemFeature(
        packageName: String,
        classLoader: ClassLoader,
    ) {
        if (packageName == SYSTEM_PACKAGE) {
            // The service-side hook makes the synthetic XML feature visible to unscoped
            // clients such as the Google app too, matching a real permissions XML entry.
            SYSTEM_SERVER_PM_CLASSES.forEach { className ->
                (XposedHelpers.findClassIfExists(className, classLoader)
                    ?: XposedHelpers.findClassIfExists(className, ClassLoader.getSystemClassLoader()))
                    ?.let(::installSystemServerHasFeatureHooks)
            }
        }
        val group = "$packageName:contextual-search-system-feature"
        val cls = XposedHelpers.findClassIfExists("android.app.ApplicationPackageManager", classLoader) ?: return
        if (!markClassHooked(cls, group)) return
        runCatching {
            XposedBridge.atomic {
                cls.declaredMethods
                    .filter { method ->
                        method.name == "hasSystemFeature" &&
                            !Modifier.isAbstract(method.modifiers) &&
                            method.returnType == java.lang.Boolean.TYPE &&
                            method.parameterTypes.firstOrNull() == String::class.java &&
                            (method.parameterCount < 2 || method.parameterTypes[1] == Int::class.javaPrimitiveType)
                    }
                    .forEach { method ->
                        val versioned = method.parameterCount >= 2
                        XposedBridge.hookInterceptor(method) { chain ->
                            if (isContextualSearchFeature(chain.getArg(0)) &&
                                (!versioned || (chain.getArg(1) as? Int ?: 0) <= 0) &&
                                FeatureConfig.enabled(FeaturePolicy.NAVIGATION)) true
                            else chain.proceed()
                        }
                    }
            }
        }.onFailure {
            unmarkClassHooked(cls, group)
            log("Failed to expose contextual-search system feature in android.app.ApplicationPackageManager", it)
        }
    }
    private fun isContextualSearchFeature(name: Any?): Boolean =
        name == CONTEXTUAL_SEARCH_SYSTEM_FEATURE || name == CONTEXTUAL_SEARCH_LIVE_TRANSLATE_FEATURE

    fun resolveStaticBooleanField(cls: Class<*>, fieldName: String): Field? =
        runCatching {
            cls.getDeclaredField(fieldName).apply {
                require(type == java.lang.Boolean.TYPE && Modifier.isStatic(modifiers))
                isAccessible = true
            }
        }.onFailure {
            log("Failed to resolve ${cls.name}#$fieldName", it)
        }.getOrNull()
}
