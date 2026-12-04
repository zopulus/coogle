package io.github.zopulus.coogle.migration

import android.app.ActivityManager
import android.content.Context
import android.os.Handler
import android.os.Message
import io.github.zopulus.coogle.FeatureConfig
import io.github.zopulus.coogle.FeaturePolicy
import io.github.zopulus.coogle.migration.compat.ModernHookBridge
import io.github.zopulus.coogle.migration.compat.ModernReflect
import java.util.IdentityHashMap

/** Deliver the original Wallet dismissal message after the native occlusion reset, not before it. */
internal object WalletKeyguardHooks {
    @Suppress("DEPRECATION")
    fun hook(loader: ClassLoader) {
        runCatching {
            val mediatorClass = ModernReflect.findClass("com.android.systemui.keyguard.KeyguardViewMediator", loader)
            val handlerField = ModernReflect.findField(mediatorClass, "mHandler")
            require(Handler::class.java.isAssignableFrom(handlerField.type))
            val ownerField = handlerField.type.declaredFields.single { it.type == mediatorClass }.apply { isAccessible = true }
            val contextField = ModernReflect.findField(mediatorClass, "mContext")
            require(Context::class.java.isAssignableFrom(contextField.type))
            val showing = ModernReflect.findField(mediatorClass, "mShowing")
            val occluded = ModernReflect.findField(mediatorClass, "mOccluded")
            require(showing.type == Boolean::class.javaPrimitiveType && occluded.type == Boolean::class.javaPrimitiveType)
            val users = ModernReflect.findField(mediatorClass, "mSelectedUserInteractor")
            val selectedUser = ModernReflect.findMethodExact(users.type, "getSelectedUserId", emptyArray())
            require(selectedUser.returnType == Int::class.javaPrimitiveType)
            val taskUser = ModernReflect.findField(ActivityManager.RunningTaskInfo::class.java, "userId")
            require(taskUser.type == Int::class.javaPrimitiveType)
            val dismissClass = ModernReflect.findClass("com.android.systemui.keyguard.KeyguardViewMediator\$DismissMessage", loader)
            val callback = ModernReflect.findField(dismissClass, "mCallback")
            require(callback.type.name == "com.android.internal.policy.IKeyguardDismissCallback")
            val resetClass = ModernReflect.findClass("com.android.systemui.statusbar.phone.StatusBarKeyguardViewManager", loader)
            val handle = ModernReflect.findMethodExact(handlerField.type, "handleMessage", arrayOf(Message::class.java))
            val reset = ModernReflect.findMethodExact(resetClass, "reset", arrayOf(Boolean::class.javaPrimitiveType!!))
            require(handle.returnType == Void.TYPE && reset.returnType == Void.TYPE)
            var state: Pending? = null
            ModernHookBridge.atomic {
                ModernHookBridge.hookInterceptor(handle) { chain ->
                    val shouldDefer = runCatching {
                        val handler = chain.thisObject as? Handler ?: return@runCatching false
                        val message = chain.getArg(0) as? Message ?: return@runCatching false
                        if (!dismissClass.isInstance(message.obj)) return@runCatching false
                        val current = state
                        // Already accepted requests must reach the original handler even if the switch changes.
                        if (current?.handler === handler && current.consumeForwarded(message)) return@runCatching false
                        if (!FeatureConfig.enabled(FeaturePolicy.WALLET)) return@runCatching false
                        if (callback.get(message.obj) == null) return@runCatching false
                        val mediator = ownerField.get(handler) ?: return@runCatching false
                        if (!showing.getBoolean(mediator) || occluded.getBoolean(mediator)) return@runCatching false
                        val context = contextField.get(mediator) as? Context ?: return@runCatching false
                        val task = context.getSystemService(ActivityManager::class.java)?.getRunningTasks(1)?.firstOrNull() ?: return@runCatching false
                        if (task.topActivity?.packageName != "com.google.android.apps.walletnfcrel" ||
                            task.baseIntent.action != "com.google.android.apps.wallet.main.QUICKDRAW" ||
                            taskUser.getInt(task) != selectedUser.invoke(users.get(mediator))) return@runCatching false
                        if (current != null && current.handler !== handler) return@runCatching false
                        val pending = current ?: Pending(handler, mediator).also { state = it }
                        pending.defer(message)
                    }.onFailure { HookLog.w("WalletKeyguardHooks", "handleMessage hook error", it) }.getOrDefault(false)
                    if (shouldDefer) {
                        HookLog.i("WalletKeyguardHooks", "Queued native Wallet dismissal until occlusion reset")
                        null
                    } else {
                        chain.proceed()
                    }
                }
                ModernHookBridge.hookInterceptor(reset) { chain ->
                    val result = chain.proceed()
                    runCatching {
                        val pending = state ?: return@runCatching
                        if (pending.hasPending() &&
                            (!showing.getBoolean(pending.mediator) || occluded.getBoolean(pending.mediator))) {
                            pending.release()
                            HookLog.i("WalletKeyguardHooks", "Forwarded original Wallet dismissal after native reset")
                        }
                    }.onFailure { HookLog.w("WalletKeyguardHooks", "reset hook error", it) }
                    result
                }
            }
            HookLog.i("WalletKeyguardHooks", "Installed native Wallet dismissal ordering")
        }.onFailure { HookLog.w("WalletKeyguardHooks", "Native keyguard binding unavailable; original behavior retained", it) }
    }

    private class Pending(val handler: Handler, val mediator: Any) {
        private val pending = ArrayList<Message>()
        private val forwarded = IdentityHashMap<Message, Boolean>()
        private var timeout: Runnable? = null

        fun consumeForwarded(message: Message): Boolean = forwarded.remove(message) != null

        fun hasPending(): Boolean = pending.isNotEmpty()

        fun defer(message: Message): Boolean {
            if (pending.size >= 8) return false
            val copy = Message.obtain(message)
            if (pending.isEmpty()) {
                val timer = object : Runnable {
                    override fun run() {
                        if (timeout === this) release()
                    }
                }
                timeout = timer
                val scheduled = try {
                    handler.postDelayed(timer, 500L)
                } catch (failure: RuntimeException) {
                    timeout = null
                    copy.recycle()
                    throw failure
                }
                if (!scheduled) {
                    timeout = null
                    copy.recycle()
                    return false
                }
            }
            pending.add(copy)
            return true
        }

        fun release() {
            val timer = timeout
            timeout = null
            val batch = pending.toList()
            pending.clear()
            if (timer != null) handler.removeCallbacks(timer)
            for (copy in batch) {
                forwarded[copy] = true
                val sent = runCatching { handler.sendMessage(copy) }
                    .onFailure { HookLog.w("WalletKeyguardHooks", "Native dismissal dispatch failed", it) }
                    .getOrDefault(false)
                if (!sent) {
                    forwarded.remove(copy)
                    copy.recycle()
                }
            }
        }
    }
}
