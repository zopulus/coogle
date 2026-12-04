package io.github.zopulus.coogle.migration

import android.content.Context
import io.github.zopulus.coogle.FeatureConfig
import io.github.zopulus.coogle.FeaturePolicy
import io.github.zopulus.coogle.migration.compat.ModernHookBridge
import io.github.zopulus.coogle.migration.compat.ModernReflect
import java.lang.reflect.Modifier
import java.util.function.Predicate

/** Allow the selected native gesture through the CN region gate and prevent duplicate dispatch. */
internal object WalletPowerHooks {
    private fun bindRegionGate(policy: Class<*>): Predicate<Any> {
        fun booleanField(name: String) = ModernReflect.findField(policy, name).also {
            require(it.type == Boolean::class.javaPrimitiveType && !Modifier.isStatic(it.modifiers))
        }
        val redefine = try {
            booleanField("mPowerButtonRedefineFeatureEnabled")
        } catch (_: NoSuchFieldException) {
            val legacy = booleanField("mShutdownChordEnabled")
            return Predicate { !legacy.getBoolean(it) }
        }
        // Current ColorOS requires both the export variant and the redefine feature.
        val export = booleanField("mIsOneplusExp")
        return Predicate { !export.getBoolean(it) || !redefine.getBoolean(it) }
    }

    fun hook(loader: ClassLoader) {
        runCatching {
            val target = ModernReflect.findClass("com.android.server.policy.OplusWalletController", loader)
            val contextField = ModernReflect.findField(target, "mContext")
            val userField = ModernReflect.findField(target, "mCurrentUserId")
            require(Context::class.java.isAssignableFrom(contextField.type))
            require(userField.type == Int::class.javaPrimitiveType)
            val gestures = ModernReflect.findClass("com.android.server.GestureLauncherService", loader)
            val nativeSelected = ModernReflect.findMethodExact(gestures, "isWalletDoubleTapPowerSettingEnabled",
                arrayOf(Context::class.java, Int::class.javaPrimitiveType!!))
            require(nativeSelected.returnType == Boolean::class.javaPrimitiveType)
            require(Modifier.isStatic(nativeSelected.modifiers))
            val quickLaunch = ModernReflect.findMethodExact(target, "isQuickLaunchSupport", emptyArray())
            require(quickLaunch.returnType == Boolean::class.javaPrimitiveType)
            val policy = ModernReflect.findClass("com.android.server.policy.PhoneWindowManagerExtImpl", loader)
            val policyContext = ModernReflect.findField(policy, "mContext")
            val policyUser = ModernReflect.findField(policy, "mCurrentUserId")
            val regionGate = bindRegionGate(policy)
            val sosCount = ModernReflect.findField(policy, "sSosPowerKeyDownCount")
            require(Context::class.java.isAssignableFrom(policyContext.type))
            require(policyUser.type == Int::class.javaPrimitiveType)
            require(sosCount.type == Int::class.javaPrimitiveType && Modifier.isStatic(sosCount.modifiers))
            val cameraGesture = ModernReflect.findMethodExact(policy, "isCameraGestureEnabled", emptyArray())
            require(cameraGesture.returnType == Boolean::class.javaPrimitiveType)
            ModernHookBridge.atomic {
                ModernHookBridge.hookInterceptor(cameraGesture) { chain ->
                    val original = chain.proceed()
                    if (original != false || !FeatureConfig.enabled(FeaturePolicy.WALLET)) return@hookInterceptor original
                    val windowPolicy = chain.thisObject ?: return@hookInterceptor original
                    // Fill only the missing regional capability; keep the original three-press SOS exclusion.
                    if (sosCount.getInt(null) == 3 || !regionGate.test(windowPolicy)) return@hookInterceptor original
                    val context = policyContext.get(windowPolicy) as? Context ?: return@hookInterceptor original
                    if (nativeSelected.invoke(null, context, policyUser.getInt(windowPolicy)) == true) true else original
                }
                ModernHookBridge.hookInterceptor(quickLaunch) { chain ->
                    val original = chain.proceed()
                    if (original != true || !FeatureConfig.enabled(FeaturePolicy.WALLET) || sosCount.getInt(null) == 3)
                        return@hookInterceptor original
                    val wallet = chain.thisObject ?: return@hookInterceptor original
                    val context = contextField.get(wallet) as? Context ?: return@hookInterceptor original
                    val userId = userField.getInt(wallet)
                    // Preserve the platform flag, resource mode, selected action and current-user checks.
                    if (nativeSelected.invoke(null, context, userId) == true) false else original
                }
            }
            HookLog.i("WalletPowerHooks", "Installed native Wallet region gate and duplicate-route guard")
        }.onFailure { HookLog.w("WalletPowerHooks", "Native wallet binding unavailable; original behavior retained", it) }
    }
}
