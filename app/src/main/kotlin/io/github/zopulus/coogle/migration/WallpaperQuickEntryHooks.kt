package io.github.zopulus.coogle.migration

import android.content.Context
import android.content.res.Resources
import android.provider.Settings
import dalvik.system.BaseDexClassLoader
import io.github.libxposed.api.XposedInterface
import io.github.zopulus.coogle.FeatureConfig
import io.github.zopulus.coogle.FeaturePolicy
import io.github.zopulus.coogle.migration.compat.ModernHookBridge
import io.github.zopulus.coogle.migration.compat.ModernReflect
import java.lang.ref.WeakReference
import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.CopyOnWriteArrayList

/** Adds the existing clock plugin models to its native editor callback. */
internal object WallpaperQuickEntryHooks {
    private var installed = false
    private val entryIds = listOf("assistant", "wallet", "qr_code_scanner", "home")

    fun install(loader: ClassLoader) {
        if (ModernReflect.findClassIfExists("d1.c", loader) != null && bind(loader)) return
        val loaderHandles = CopyOnWriteArrayList<XposedInterface.HookHandle>()
        BaseDexClassLoader::class.java.declaredConstructors.forEach { constructor ->
            loaderHandles += ModernHookBridge.hookInterceptor(constructor) { chain ->
                val result = chain.proceed()
                if (chain.args.any { it is String && it.contains("KeyguardClockBase") }) {
                    (chain.thisObject as? ClassLoader)?.let { pluginLoader ->
                        if (bind(pluginLoader)) {
                            loaderHandles.forEach { handle -> runCatching { handle.unhook() } }
                            loaderHandles.clear()
                        }
                    }
                }
                result
            }
        }
    }

    @Synchronized
    private fun bind(loader: ClassLoader): Boolean {
        if (installed) return true
        return runCatching {
            val manager = ModernReflect.findClass("d1.c", loader)
            val model = ModernReflect.findClass("d1.a", loader)
            val callbackType = ModernReflect.findClass("b.j", loader)
            val constructor = manager.getDeclaredConstructor(Context::class.java, Context::class.java, callbackType)
            val modelConstructor = model.getDeclaredConstructor(String::class.java, String::class.java,
                Int::class.javaPrimitiveType, String::class.java, String::class.java, String::class.java,
                Boolean::class.javaPrimitiveType, Boolean::class.javaPrimitiveType, Int::class.javaPrimitiveType)
            val key = ModernReflect.findField(model, "a")
            val hostContextField = ModernReflect.findField(manager, "a")
            val pluginContextField = ModernReflect.findField(manager, "b")
            require(Context::class.java.isAssignableFrom(hostContextField.type) &&
                Context::class.java.isAssignableFrom(pluginContextField.type))
            val callbackField = ModernReflect.findField(manager, "c")
            val callbackKind = ModernReflect.findField(callbackType, "a")
            val invoke = ModernReflect.findMethodExact(callbackType, "invoke", arrayOf(Any::class.java))
            val titleIds = Collections.synchronizedMap(WeakHashMap<Resources, Map<String, Int>>())
            val owners = Collections.synchronizedMap(WeakHashMap<Any, WeakReference<Any>>())
            ModernHookBridge.atomic {
                ModernHookBridge.hookInterceptor(constructor) { chain ->
                    val result = chain.proceed()
                    chain.thisObject?.let { owner ->
                        callbackField.get(owner)?.let { callback -> owners[callback] = WeakReference(owner) }
                    }
                    result
                }
                ModernHookBridge.hookInterceptor(invoke) { chain ->
                    if (!FeatureConfig.enabled(FeaturePolicy.QUICK_ENTRIES)) return@hookInterceptor chain.proceed()
                    val callback = chain.thisObject ?: return@hookInterceptor chain.proceed()
                    if (callbackKind.getInt(callback) != 3) return@hookInterceptor chain.proceed()
                    val owner = owners[callback]?.get() ?: return@hookInterceptor chain.proceed()
                    val original = chain.getArg(0) as? List<*> ?: return@hookInterceptor chain.proceed()
                    val present = HashSet<String>(original.size)
                    var insertionIndex = original.size
                    original.forEachIndexed { index, entry ->
                        val id = entry?.let { key.get(it) as? String } ?: return@forEachIndexed
                        present.add(id)
                        if (id == "add") insertionIndex = index
                    }
                    if (entryIds.all(present::contains)) return@hookInterceptor chain.proceed()
                    val pluginContext = pluginContextField.get(owner) as Context
                    val resources = pluginContext.resources
                    val ids = titleIds[resources] ?: entryIds.associateWith { id ->
                        val name = if (id == "home") "base_ui_affordance_homecontrol" else "base_ui_affordance_$id"
                        resources.getIdentifier(name, "string", pluginContext.packageName).also {
                            require(it != 0) { "Missing native resource $name" }
                        }
                    }.also { titleIds[resources] = it }
                    val completed = ArrayList(original)
                    fun add(id: String, icon: String, enabled: Boolean = true, packageName: String = "") {
                        if (id in present) return
                        val entry = modelConstructor.newInstance(id, resources.getString(ids.getValue(id)), 0,
                            "${icon}_icon", "${icon}_new", packageName, true, enabled, 0)
                        completed.add(insertionIndex++, entry)
                    }
                    if ("assistant" !in present) {
                        val hostContext = hostContextField.get(owner) as Context
                        val geminiAvailable = runCatching {
                            hostContext.applicationContext.packageManager
                                .getApplicationInfo("com.google.android.apps.bard", 0).enabled
                        }.getOrDefault(false)
                        add("assistant", if (geminiAvailable) "affordance_digital_assistant" else "affordance_assistant",
                            packageName = "com.google.android.apps.bard")
                    }
                    // Use SystemUI's current status, not the plugin observer's initialization snapshot.
                    if ("wallet" !in present)
                        add("wallet", "affordance_pay", Settings.System.getInt(pluginContext.contentResolver,
                            "oplus_wallet_enable_state", 0) == 1)
                    add("qr_code_scanner", "affordance_scanner")
                    if ("home" !in present)
                        add("home", "affordance_homecontrol", Settings.System.getInt(pluginContext.contentResolver,
                            "oplus_home_controller_enable_state", 0) == 1)
                    chain.proceed(arrayOf(completed))
                }
            }
            installed = true
            HookLog.i("NativeQuickEntries", "Restored native wallpaper clock editor entries")
            true
        }.getOrElse {
            HookLog.w("NativeQuickEntries", "Clock editor binding unavailable; original behavior retained", it)
            false
        }
    }
}
