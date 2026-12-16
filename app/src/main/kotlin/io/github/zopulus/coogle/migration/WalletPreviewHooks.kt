package io.github.zopulus.coogle.migration

import android.app.ActivityManager
import android.app.KeyguardManager
import android.content.Context
import android.content.ComponentName
import android.content.Intent
import io.github.zopulus.coogle.FeatureConfig
import io.github.zopulus.coogle.FeaturePolicy
import io.github.zopulus.coogle.migration.compat.ModernHookBridge
import io.github.zopulus.coogle.migration.compat.ModernReflect
import java.io.File
import java.security.MessageDigest
import java.util.ArrayDeque
import java.util.HexFormat

/** Preserve the observed original initial-preview gate, without changing Google's auth result. */
internal object WalletPreviewHooks {
    private data class Spec(
        val model: String,
        val callback: String,
        val callbackMethod: String,
        val result: String,
        val unwrapClass: String,
        val unwrapParam: String,
        val unitClass: String,
        val cardField: String,
        val valuablesField: String,
    )
    // 26.49 routes QUICKDRAW to its own PresentationModeActivity. The native
    // verification flow already opens the preview after one successful unlock.
    private const val NATIVE_26_49 = "d1a2678aca1b1fd9dabad74daab9ddd66114d47d21b7c5c80e85fec8d577c659"
    private val verifiedSpecs = mapOf(
        "cb824c84a17b28b5bb13e485af3460719ba209ece789e5a454813806bd18130e" to
            Spec("xir", "xht", "b", "qag", "axcc", "axch", "brat", "g", "h"),
        "bffd1fa32c0aef7b4ae00e33f69630b4a69bcd988c3a437b13889043afe02e6a" to
            Spec("xhb", "xgh", "invokeSuspend", "qba", "ayid", "ayii", "btfu", "f", "g"),
        "82387202ede45abf5b3f187d96fbaa7a72f41daa1bf2c26aa310c1feb8460b8d" to
            Spec("xmh", "xln", "invokeSuspend", "qif", "ayua", "ayuf", "btyt", "f", "g"),
    )
    private const val WALLET = "com.google.android.apps.walletnfcrel"
    private const val PRESENTATION = "com.google.android.apps.wallet.pmode.PresentationModeActivity"
    private const val QUICKDRAW = "com.google.android.apps.wallet.main.QUICKDRAW"
    private val paymentExtras = listOf("paymentCardInfo", "safePaymentCardInfo", "valuables", "eventType",
        "failedReason", "failedUiInfo", "merchantName", "isTransit", "idCardDocumentRequestBytes")
    private data class Initializing(val model: Any?, val preview: Boolean)
    private val initializing = ThreadLocal<ArrayDeque<Initializing>>()

    fun install(loader: ClassLoader, apk: String, dataDir: String) {
        if (!FeatureConfig.enabled(FeaturePolicy.WALLET)) return
        runCatching {
            // This authentication-sensitive binding is verified against complete APK digests only.
            // Cache the digest in Wallet's private dataDir keyed by APK size and mtime so cold starts avoid re-reading base.apk.
            val digest = resolveApkSha256(File(apk), dataDir)
            if (digest == NATIVE_26_49) {
                HookLog.i("WalletPreview", "Wallet 26.49 native QUICKDRAW preview")
                return
            }
            val spec = verifiedSpecs[digest]
            if (spec == null) {
                HookLog.w("WalletPreview", "Unverified Wallet version; original authentication retained")
                return
            }
            bindVerified(loader, spec)
        }.onFailure { HookLog.w("WalletPreview", "Preview binding unavailable; original authentication retained", it) }
    }

    private fun resolveApkSha256(apkFile: File, dataDir: String): String {
        val stamp = "${apkFile.length()}:${apkFile.lastModified()}:"
        val cacheFile = if (dataDir.isNotEmpty()) File(dataDir, "coogle_wallet_spec_v1.cache") else null
        if (cacheFile != null) {
            val cached = runCatching { cacheFile.readText(Charsets.UTF_8).trim() }.getOrNull()
            if (cached != null && cached.startsWith(stamp) && cached.length == stamp.length + 64) {
                return cached.substring(stamp.length)
            }
        }
        val digest = MessageDigest.getInstance("SHA-256")
        apkFile.inputStream().use { input ->
            val buffer = ByteArray(65536)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        val hex = HexFormat.of().formatHex(digest.digest())
        if (cacheFile != null) {
            runCatching { cacheFile.writeText(stamp + hex, Charsets.UTF_8) }
        }
        return hex
    }

    // Also accept the explicit native preview task when the launcher omits QUICKDRAW.
    // Stay out of payment, transit and deep-link launches.
    fun isPreviewTask(top: ComponentName?, intent: Intent): Boolean {
        if (top?.packageName != WALLET || paymentExtras.any(intent::hasExtra)) return false
        return intent.action == QUICKDRAW || (intent.action == null && intent.data == null &&
            top.className == PRESENTATION && intent.component == top && intent.extras?.isEmpty != false)
    }

    private fun bindVerified(loader: ClassLoader, spec: Spec) {
        val modelType = ModernReflect.findClass(spec.model, loader)
        val callbackType = ModernReflect.findClass(spec.callback, loader)
        val resultType = ModernReflect.findClass(spec.result, loader)
        val recent = ModernReflect.findField(resultType, "a")
        require(recent.type == Boolean::class.javaPrimitiveType)
        val modelField = ModernReflect.findField(callbackType, "b")
        require(modelField.type == modelType)
        val responseField = ModernReflect.findField(callbackType, "a")
        val contextField = ModernReflect.findField(modelType, "b")
        require(Context::class.java.isAssignableFrom(contextField.type))
        val uiMethod = ModernReflect.findMethodExact(modelType, "a", emptyArray())
        val cardField = ModernReflect.findField(uiMethod.returnType, spec.cardField)
        require(cardField.type.name == "com.google.android.gms.tapandpay.firstparty.CardInfo")
        val valuablesField = ModernReflect.findField(uiMethod.returnType, spec.valuablesField)
        require(List::class.java.isAssignableFrom(valuablesField.type))
        val requestFlowField = ModernReflect.findField(modelType, "q")
        val requestValueMethod = requestFlowField.type.getMethod("e").apply { isAccessible = true }
        val unwrap = ModernReflect.findClass(spec.unwrapClass, loader).declaredMethods.single {
            it.name == "a" && it.parameterTypes.map(Class<*>::getName) == listOf(spec.unwrapParam)
        }.apply { isAccessible = true }
        val unit = ModernReflect.findClass(spec.unitClass, loader).getDeclaredField("a").apply { isAccessible = true }.get(null)
        val callbackMethod = ModernReflect.findMethodExact(callbackType, spec.callbackMethod, arrayOf(Any::class.java))
        val constructor = modelType.declaredConstructors.single()
        require(Context::class.java.isAssignableFrom(constructor.parameterTypes.first()))
        ModernHookBridge.atomic {
            ModernHookBridge.hookInterceptor(constructor) { chain ->
                val stack = initializing.get() ?: ArrayDeque<Initializing>().also(initializing::set)
                val preview = runCatching {
                    FeatureConfig.enabled(FeaturePolicy.WALLET) && isBarePreview(chain.getArg(0) as Context)
                }.getOrDefault(false)
                stack.addLast(Initializing(chain.thisObject, preview))
                try {
                    chain.proceed()
                } finally {
                    stack.removeLast()
                    if (stack.isEmpty()) initializing.remove()
                }
            }
            ModernHookBridge.hookInterceptor(callbackMethod) { chain ->
                val window = initializing.get()?.peekLast()
                if (window != null && window.preview && chain.getArg(0) === unit && FeatureConfig.enabled(FeaturePolicy.WALLET)) {
                    val keepInitialPreview = runCatching {
                        val receiver = chain.thisObject ?: return@runCatching false
                        val model = modelField.get(receiver) ?: return@runCatching false
                        if (model !== window.model) return@runCatching false
                        val response = unwrap.invoke(null, responseField.get(receiver))
                        if (!resultType.isInstance(response) || !recent.getBoolean(response)) return@runCatching false
                        val context = contextField.get(model) as Context
                        if (!context.getSystemService(KeyguardManager::class.java).isDeviceLocked) return@runCatching false
                        val ui = uiMethod.invoke(model) ?: return@runCatching false
                        if (cardField.get(ui) != null ||
                            (valuablesField.get(ui) as List<*>).isNotEmpty()) return@runCatching false
                        requestValueMethod.invoke(requestFlowField.get(model)) == false
                    }.getOrDefault(false)
                    if (keepInitialPreview) {
                        // The callback only sets the preview request here, then returns coroutine Unit.
                        // Neither authentication data nor an already requested CVM is cleared.
                        HookLog.i("WalletPreview", "Native recent-auth initial preview retained")
                        return@hookInterceptor unit
                    }
                }
                chain.proceed()
            }
        }
        HookLog.i("WalletPreview", "Verified initial-preview gate installed")
    }

    @Suppress("DEPRECATION")
    private fun isBarePreview(context: Context): Boolean {
        val task = context.getSystemService(ActivityManager::class.java).getRunningTasks(1).firstOrNull() ?: return false
        val top = task.topActivity ?: return false
        if (top.packageName != WALLET || top.className != PRESENTATION) return false
        val intent = task.baseIntent
        return intent.action == QUICKDRAW && paymentExtras.none(intent::hasExtra)
    }
}
