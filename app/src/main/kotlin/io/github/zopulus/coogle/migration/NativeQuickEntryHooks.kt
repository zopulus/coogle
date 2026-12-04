package io.github.zopulus.coogle.migration

import android.app.role.RoleManager
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Resources
import android.os.Bundle
import io.github.zopulus.coogle.FeatureConfig
import io.github.zopulus.coogle.FeaturePolicy
import io.github.zopulus.coogle.migration.compat.ModernHookBridge
import io.github.zopulus.coogle.migration.compat.ModernReflect

/** Expose existing native entries; their actions and setup requirements remain native. */
internal object NativeQuickEntryHooks {
    private val internationalOrder = listOf(
        "assistant", "wallet", "home", "flashlight", "pictorial", "snapchat", "qr_code_scanner",
    )

    private fun completeLockscreenEntries(existing: Array<String>, nativeSnapchatAvailable: Boolean): Array<String> {
        val keys = LinkedHashSet<String>(existing.size + 5)
        keys.addAll(existing)
        val hasNone = keys.remove("none")
        keys += "assistant"
        keys += "wallet"
        keys += "qr_code_scanner"
        keys += "home"
        if (nativeSnapchatAvailable) keys += "snapchat"
        val ordered = ArrayList<String>(keys.size + if (hasNone) 1 else 0)
        for (key in internationalOrder) if (keys.remove(key)) ordered += key
        ordered.addAll(keys)
        if (hasNone) ordered += "none"
        return ordered.toTypedArray()
    }

    fun install(loader: ClassLoader) {
        installPart("lockscreen picker") { hookPicker(loader) }
        installPart("assistant icon") { hookAssistantIcon(loader) }
        installPart("wallet tile") { hookWalletTile(loader) }
        installPart("QR scanner tile") { hookScannerTile(loader) }
    }

    private inline fun installPart(name: String, block: () -> Unit) {
        runCatching(block).onSuccess { HookLog.i("NativeQuickEntries", "Restored $name") }
            .onFailure { HookLog.w("NativeQuickEntries", "Could not restore $name; original behavior retained", it) }
    }

    private fun hookPicker(loader: ClassLoader) {
        val cls = ModernReflect.findClass("com.oplus.keyguard.settings.AffordanceActivity\$SettingsFragment", loader)
        val getResources = ModernReflect.findMethodExact(cls, "getResources", emptyArray())
        val getContext = ModernReflect.findMethodExact(cls, "getContext", emptyArray())
        val snapApp = runCatching {
            val type = ModernReflect.findClass(
                "com.oplus.systemui.keyguard.data.quickaffordance.snapchat.SnapchatAppData", loader)
            val instance = ModernReflect.findField(type, "INSTANCE").get(null)
            val support = ModernReflect.findMethodExact(type, "isSupportShortCut", arrayOf(Context::class.java))
            val check: (Context) -> Boolean = { support.invoke(instance, it) == true }
            check
        }.getOrNull()
        val create = ModernReflect.findMethodExact(cls, "onCreatePreferences", arrayOf(Bundle::class.java, String::class.java))
        val getArray = Resources::class.java.getDeclaredMethod("getStringArray", Int::class.javaPrimitiveType)
        val module = ModernHookBridge.requireModule()
        module.hook(create).intercept { chain ->
            if (!FeatureConfig.enabled(FeaturePolicy.QUICK_ENTRIES)) return@intercept chain.proceed()
            val resources = getResources.invoke(chain.thisObject) as Resources
            val id = resources.getIdentifier("config_keyguardQuickAffordanceKey", "array", "com.android.systemui")
            if (id == 0) return@intercept chain.proceed()
            val context = getContext.invoke(chain.thisObject) as? Context
            val snapAvailable = context != null && runCatching { snapApp?.invoke(context) == true }.getOrDefault(false)
            // This resource hook exists only while the native picker is being built.
            val handle = module.hook(getArray).intercept { read ->
                val result = read.proceed()
                if (read.thisObject === resources && read.args[0] == id) {
                    @Suppress("UNCHECKED_CAST")
                    completeLockscreenEntries(result as Array<String>, snapAvailable)
                } else result
            }
            try { chain.proceed() } finally { handle.unhook() }
        }
    }

    private fun hookAssistantIcon(loader: ClassLoader) {
        val appInfoUtil = ModernReflect.findClass(
            "com.oplus.systemui.keyguard.domain.quickaffordance.util.AppInfoUtil", loader)
        val isSystemApp = ModernReflect.findMethodExact(appInfoUtil, "isSystemApp", arrayOf(Context::class.java))
        require(isSystemApp.returnType == Boolean::class.javaPrimitiveType)
        val combineLambda = ModernReflect.findClass(
            "com.oplus.systemui.keyguard.data.quickaffordance.OplusAssistantQuickAffordanceConfig\$special\$\$inlined\$combine\$1\$3",
            loader)
        val invokeSuspend = ModernReflect.findMethodExact(combineLambda, "invokeSuspend", arrayOf(Any::class.java))
        ModernHookBridge.atomic {
            // Same native Gemini/Assistant icon choice as EXP builds, without requiring /product preinstall.
            ModernHookBridge.hookInterceptor(isSystemApp) { chain ->
                if (!FeatureConfig.enabled(FeaturePolicy.QUICK_ENTRIES)) return@hookInterceptor chain.proceed()
                val context = chain.args.firstOrNull() as? Context ?: return@hookInterceptor false
                runCatching {
                    context.packageManager.getApplicationInfo("com.google.android.apps.bard", 0).enabled
                }.getOrDefault(false)
            }
            ModernHookBridge.hookInterceptor(invokeSuspend) { chain ->
                AssistantSystemUiHooks.withExpRegion(FeatureConfig.enabled(FeaturePolicy.QUICK_ENTRIES)) {
                    chain.proceed()
                }
            }
        }
    }

    private fun hookWalletTile(loader: ClassLoader) {
        val cls = ModernReflect.findClass("com.android.systemui.qs.tiles.QuickAccessWalletTile", loader)
        val contextField = ModernReflect.findField(cls, "mContext")
        val hostField = ModernReflect.findField(cls, "mHost")
        val getUserId = ModernReflect.findMethodExact(hostField.type, "getUserId", emptyArray())
        val isAvailable = ModernReflect.findMethodExact(cls, "isAvailable", emptyArray())
        ModernHookBridge.hookInterceptor(isAvailable) { chain ->
            if (!FeatureConfig.enabled(FeaturePolicy.QUICK_ENTRIES)) return@hookInterceptor chain.proceed()
            val tile = chain.thisObject ?: return@hookInterceptor chain.proceed()
            val context = contextField.get(tile) as Context
            val pm = context.packageManager
            val walletRoleAvailable = getUserId.invoke(hostField.get(tile)) == 0 &&
                context.getSystemService(RoleManager::class.java).isRoleAvailable("android.app.role.WALLET")
            // Same native conditions, excluding only the export-region test.
            (walletRoleAvailable || pm.hasSystemFeature(PackageManager.FEATURE_NFC_HOST_CARD_EMULATION)) &&
                !pm.hasSystemFeature("org.chromium.arc")
        }
    }

    private fun hookScannerTile(loader: ClassLoader) {
        val cls = ModernReflect.findClass("com.oplus.systemui.qs.tiles.OplusQRCodeScannerTile", loader)
        val controllerField = ModernReflect.findField(cls, "qrCodeScannerController")
        val cameraAvailable = ModernReflect.findMethodExact(controllerField.type, "isCameraAvailable", emptyArray())
        val isAvailable = ModernReflect.findMethodExact(cls, "isAvailable", emptyArray())
        ModernHookBridge.hookInterceptor(isAvailable) { chain ->
            if (!FeatureConfig.enabled(FeaturePolicy.QUICK_ENTRIES)) return@hookInterceptor chain.proceed()
            val tile = chain.thisObject ?: return@hookInterceptor chain.proceed()
            cameraAvailable.invoke(controllerField.get(tile))
        }
    }
}
