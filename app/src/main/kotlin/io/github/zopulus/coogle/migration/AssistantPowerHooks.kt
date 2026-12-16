// Derived from MiToverG422/ONextBox, commit 1ce6ad3559c9c6ba33f8d8179b1ede55198961e2. GPL-3.0. See LICENSE and NOTICE.txt.
package io.github.zopulus.coogle.migration

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import io.github.zopulus.coogle.migration.AssistantRuntime.SECURE_DISABLE_GOOGLE_ASSIST_POWER_WAKEUP
import io.github.zopulus.coogle.migration.AssistantRuntime.SYSTEM_QUICK_TURN_ON_VOICE_ASSISTANT
import io.github.zopulus.coogle.migration.AssistantRuntime.findContext
import io.github.zopulus.coogle.migration.AssistantRuntime.installedHooks
import io.github.zopulus.coogle.migration.AssistantRuntime.log
import io.github.zopulus.coogle.migration.AssistantVoiceHooks.contextForUser
import io.github.zopulus.coogle.migration.AssistantRuntime.resolveDefaultAssistant
import io.github.zopulus.coogle.migration.AssistantRuntime.systemContext
import io.github.zopulus.coogle.migration.AssistantVoiceHooks.refreshLiveAssistantBinding
import io.github.zopulus.coogle.migration.compat.ModernHookBridge as XposedBridge
import io.github.zopulus.coogle.migration.compat.ModernReflect as XposedHelpers
import java.lang.reflect.Field

internal object AssistantPowerHooks {
    private class PowerFields(cls: Class<*>) {
        val speechAssistForBreeno: Field = XposedHelpers.findField(cls, "mSpeechAsssistForBreeno")
        val hasGoogleAssistant: Field = XposedHelpers.findField(cls, "mhasGoogleAssistant")
        private val currentUserId = XposedHelpers.findField(cls, "mCurrentUserId")
        fun user(source: Any) = currentUserId.get(source) as Int
        val speechEnabledMap: Field = XposedHelpers.findField(cls, "mSpeechEnabledMap")
    }

    /** Power-key assistant routing. */
    fun hookNativePowerLongPress(packageName: String, classLoader: ClassLoader) {
        val cls = XposedHelpers.findClassIfExists(
            "com.android.server.policy.PhoneWindowManagerExtImpl",
            classLoader,
        ) ?: return
        val key = "$packageName:native-power-long-press:${cls.name}"
        if (!installedHooks.add(key)) return
        runCatching {
            val fields = PowerFields(cls)
            XposedBridge.atomic {
                val targets = cls.declaredMethods
                    .filter { method ->
                        method.name == "startSpeech" &&
                            method.parameterTypes.contentEquals(
                                arrayOf(
                                    Integer.TYPE,
                                    Integer.TYPE,
                                    java.lang.Long.TYPE,
                                ),
                            )
                    }
                check(targets.isNotEmpty()) { "C17 startSpeech(int, int, long) was not found" }
                targets.forEach { method ->
                    XposedBridge.hookInterceptor(method) { chain ->
                        chain.thisObject?.let { source ->
                            findContext(source)?.let { context ->
                                val user = fields.user(source)
                                runCatching { applyC17NativePowerConfiguration(fields, source, userContext(context, user), user) }
                                    .onFailure { log("Cannot read current user power choice", it) }
                            }
                        }
                        chain.proceed()
                    }
                }
                XposedBridge.hookAllInterceptors(cls, "isSpeechDisabled") { chain ->
                    val context = findContext(chain.thisObject) ?: systemContext ?: return@hookAllInterceptors chain.proceed()
                    val user = fields.user(chain.thisObject ?: return@hookAllInterceptors chain.proceed())
                    val scoped = runCatching { userContext(context, user) }.getOrNull()
                        ?: return@hookAllInterceptors chain.proceed()
                    !isPowerAssistantEnabled(scoped)
                }
                XposedBridge.hookAllInterceptors(cls, "registerSettingsForOplusLocked") { chain ->
                    val result = chain.proceed()
                    val source = chain.thisObject ?: return@hookAllInterceptors result
                    val context = findContext(source) ?: systemContext ?: return@hookAllInterceptors result
                    runCatching {
                        registerPowerSettingBridge(fields, source, context)
                    }.onFailure { log("Failed to register ColorOS 17 power setting bridge", it) }
                    result
                }
                log("Hooked the ColorOS 17 native power-button assistant entry")
            }
        }.onFailure {
            installedHooks.remove(key)
            log("Failed to hook the ColorOS 17 native power-button assistant entry", it)
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun applyC17NativePowerConfiguration(fields: PowerFields, source: Any, context: Context, userId: Int) {
        if (fields.user(source) != userId) return
        runCatching {
            fields.speechAssistForBreeno.setBoolean(source, false)
            fields.hasGoogleAssistant.setBoolean(source, resolveDefaultAssistant(context) != null)

            // C17 EXP stores 0=enabled, 1=disabled and -1=not configured/show guide.
            // Keep those values unchanged so the stock startSpeech() state machine remains intact.
            val internationalPowerState = Settings.Secure.getInt(
                context.contentResolver,
                SECURE_DISABLE_GOOGLE_ASSIST_POWER_WAKEUP,
                -1,
            )
            val enabledMap = fields.speechEnabledMap.get(source) as? MutableMap<Any?, Any?>
            enabledMap?.set(userId, internationalPowerState)
        }.onFailure {
            log("Failed to select the ColorOS 17 native power assistant route", it)
        }
    }

    private class Binding(val user: Int, val context: Context, val observers: List<ContentObserver>)
    @Volatile private var binding: Binding? = null
    private var listening = false
    private val handler by lazy { Handler(Looper.getMainLooper()) }

    private fun userContext(base: Context, user: Int): Context =
        binding?.takeIf { it.user == user }?.context ?: contextForUser(base, user)

    // Serialize observer replacement and reject callbacks posted by the previous user.
    private fun registerPowerSettingBridge(fields: PowerFields, source: Any, base: Context) {
        handler.post {
            runCatching {
                if (!listening) {
                    base.registerReceiver(object : BroadcastReceiver() {
                        override fun onReceive(context: Context, intent: Intent) {
                            registerPowerSettingBridge(fields, source, base)
                        }
                    }, IntentFilter("android.intent.action.USER_SWITCHED"), Context.RECEIVER_NOT_EXPORTED)
                    listening = true
                }
                bindPowerUser(fields, source, base)
            }.onFailure { log("Failed to bind power assistant settings", it) }
        }
    }

    private fun bindPowerUser(fields: PowerFields, source: Any, base: Context) {
        val user = fields.user(source)
        if (user < 0) return
        val old = binding
        if (old?.user == user) {
            applyC17NativePowerConfiguration(fields, source, old.context, user)
            return
        }
        val context = contextForUser(base, user)
        val resolver = context.contentResolver
        fun observer(domestic: Boolean) = object : ContentObserver(handler) {
            override fun onChange(selfChange: Boolean) {
                if (binding?.context !== context || fields.user(source) != user) return
                runCatching {
                    if (domestic) syncPowerChoiceFromDomesticSetting(fields, source, context, user)
                    else syncPowerChoiceFromInternationalSetting(fields, source, context, user)
                }.onFailure { log("Failed to sync power assistant settings", it) }
            }
        }
        val domestic = observer(true)
        val international = observer(false)
        resolver.registerContentObserver(Settings.System.getUriFor(SYSTEM_QUICK_TURN_ON_VOICE_ASSISTANT), false, domestic)
        try {
            resolver.registerContentObserver(Settings.Secure.getUriFor(SECURE_DISABLE_GOOGLE_ASSIST_POWER_WAKEUP), false, international)
        } catch (failure: Throwable) {
            resolver.unregisterContentObserver(domestic)
            throw failure
        }
        binding = Binding(user, context, listOf(domestic, international))
        old?.observers?.forEach { old.context.contentResolver.unregisterContentObserver(it) }
        lastObservedPowerAssistantChoice = Settings.System.getInt(resolver, SYSTEM_QUICK_TURN_ON_VOICE_ASSISTANT, 1) != 0
        if (Settings.Secure.getInt(resolver, SECURE_DISABLE_GOOGLE_ASSIST_POWER_WAKEUP, -1) == -1)
            syncPowerChoiceFromDomesticSetting(fields, source, context, user)
        else syncPowerChoiceFromInternationalSetting(fields, source, context, user)
    }

    private fun syncPowerChoiceFromDomesticSetting(fields: PowerFields, source: Any, context: Context, userId: Int) {
        val resolver = context.contentResolver
        val domesticValue = Settings.System.getInt(
            resolver,
            SYSTEM_QUICK_TURN_ON_VOICE_ASSISTANT,
            1,
        )
        val assistantEnabled = domesticValue != 0
        val previousAssistantEnabled = lastObservedPowerAssistantChoice
        lastObservedPowerAssistantChoice = assistantEnabled
        val targetInternationalValue = if (assistantEnabled) 0 else 1
        val currentInternationalValue = Settings.Secure.getInt(
            resolver,
            SECURE_DISABLE_GOOGLE_ASSIST_POWER_WAKEUP,
            -1,
        )
        if (currentInternationalValue != targetInternationalValue) {
            Settings.Secure.putInt(
                resolver,
                SECURE_DISABLE_GOOGLE_ASSIST_POWER_WAKEUP,
                targetInternationalValue,
            )
        }
        applyC17NativePowerConfiguration(fields, source, context, userId)
        if (assistantEnabled && previousAssistantEnabled == false && fields.user(source) == userId) {
            refreshLiveAssistantBinding(context, userId)
        }
    }

    private fun syncPowerChoiceFromInternationalSetting(fields: PowerFields, source: Any, context: Context, userId: Int) {
        val resolver = context.contentResolver
        val internationalValue = Settings.Secure.getInt(
            resolver,
            SECURE_DISABLE_GOOGLE_ASSIST_POWER_WAKEUP,
            -1,
        )
        if (internationalValue == -1) return
        val targetDomesticValue = if (internationalValue == 1) 0 else 1
        if (Settings.System.getInt(
                resolver,
                SYSTEM_QUICK_TURN_ON_VOICE_ASSISTANT,
                1,
            ) != targetDomesticValue
        ) {
            Settings.System.putInt(
                resolver,
                SYSTEM_QUICK_TURN_ON_VOICE_ASSISTANT,
                targetDomesticValue,
            )
        }
        applyC17NativePowerConfiguration(fields, source, context, userId)
    }

    fun isPowerAssistantEnabled(context: Context?): Boolean {
        context ?: return false
        val resolver = context.contentResolver
        return when (Settings.Secure.getInt(
            resolver,
            SECURE_DISABLE_GOOGLE_ASSIST_POWER_WAKEUP,
            -1,
        )) {
            1 -> false
            0 -> true
            else -> Settings.System.getInt(
                resolver,
                SYSTEM_QUICK_TURN_ON_VOICE_ASSISTANT,
                1,
            ) != 0
        }
    }

    @Volatile
    private var lastObservedPowerAssistantChoice: Boolean? = null
}
