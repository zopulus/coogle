// Derived from MiToverG422/ONextBox, commit 1ce6ad3559c9c6ba33f8d8179b1ede55198961e2. GPL-3.0. See LICENSE and NOTICE.txt.
package io.github.zopulus.coogle.migration

import android.content.Context
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import io.github.zopulus.coogle.migration.AssistantRuntime.SECURE_DISABLE_GOOGLE_ASSIST_POWER_WAKEUP
import io.github.zopulus.coogle.migration.AssistantRuntime.SYSTEM_QUICK_TURN_ON_VOICE_ASSISTANT
import io.github.zopulus.coogle.migration.AssistantRuntime.findContext
import io.github.zopulus.coogle.migration.AssistantRuntime.installedHooks
import io.github.zopulus.coogle.migration.AssistantRuntime.log
import io.github.zopulus.coogle.migration.AssistantRuntime.resolveCurrentUserId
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
        val currentUserId: Field = XposedHelpers.findField(cls, "mCurrentUserId")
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
                                applyC17NativePowerConfiguration(fields, source, context)
                            }
                        }
                        chain.proceed()
                    }
                }
                XposedBridge.hookAllInterceptors(cls, "isSpeechDisabled") { chain ->
                    val context = findContext(chain.thisObject) ?: systemContext ?: return@hookAllInterceptors chain.proceed()
                    !isPowerAssistantEnabled(context)
                }
                XposedBridge.hookAllInterceptors(cls, "registerSettingsForOplusLocked") { chain ->
                    val result = chain.proceed()
                    val source = chain.thisObject ?: return@hookAllInterceptors result
                    val context = findContext(source) ?: systemContext ?: return@hookAllInterceptors result
                    runCatching {
                        registerPowerSettingBridge(fields, source, context)
                        applyC17NativePowerConfiguration(fields, source, context)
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
    private fun applyC17NativePowerConfiguration(fields: PowerFields, source: Any, context: Context) {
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
            val currentUser = fields.currentUserId.get(source) as? Int ?: 0
            val enabledMap = fields.speechEnabledMap.get(source) as? MutableMap<Any?, Any?>
            enabledMap?.set(currentUser, internationalPowerState)
        }.onFailure {
            log("Failed to select the ColorOS 17 native power assistant route", it)
        }
    }

    private fun registerPowerSettingBridge(fields: PowerFields, source: Any, context: Context) {
        if (powerSettingBridgeObservers != null) return
        synchronized(this) {
            if (powerSettingBridgeObservers != null) return
            val resolver = context.contentResolver
            val handler = Handler(Looper.getMainLooper())
            val domesticObserver = object : ContentObserver(handler) {
                override fun onChange(selfChange: Boolean) {
                    syncPowerChoiceFromDomesticSetting(fields, source, context)
                }
            }
            val internationalObserver = object : ContentObserver(handler) {
                override fun onChange(selfChange: Boolean) {
                    syncPowerChoiceFromInternationalSetting(fields, source, context)
                }
            }
            resolver.registerContentObserver(
                Settings.System.getUriFor(SYSTEM_QUICK_TURN_ON_VOICE_ASSISTANT),
                false,
                domesticObserver,
            )
            resolver.registerContentObserver(
                Settings.Secure.getUriFor(SECURE_DISABLE_GOOGLE_ASSIST_POWER_WAKEUP),
                false,
                internationalObserver,
            )
            powerSettingBridgeObservers = listOf(domesticObserver, internationalObserver)
            lastObservedPowerAssistantChoice = Settings.System.getInt(
                resolver,
                SYSTEM_QUICK_TURN_ON_VOICE_ASSISTANT,
                1,
            ) != 0

            if (Settings.Secure.getInt(
                    resolver,
                    SECURE_DISABLE_GOOGLE_ASSIST_POWER_WAKEUP,
                    -1,
                ) == -1
            ) {
                syncPowerChoiceFromDomesticSetting(fields, source, context)
            } else {
                syncPowerChoiceFromInternationalSetting(fields, source, context)
            }
            log("Connected the ColorOS power-button UI to the international assistant setting")
        }
    }

    private fun syncPowerChoiceFromDomesticSetting(fields: PowerFields, source: Any, context: Context) {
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
        applyC17NativePowerConfiguration(fields, source, context)
        if (assistantEnabled && previousAssistantEnabled == false) {
            refreshLiveAssistantBinding(context, resolveCurrentUserId())
        }
    }

    private fun syncPowerChoiceFromInternationalSetting(fields: PowerFields, source: Any, context: Context) {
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
        applyC17NativePowerConfiguration(fields, source, context)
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
    private var powerSettingBridgeObservers: List<ContentObserver>? = null
    @Volatile
    private var lastObservedPowerAssistantChoice: Boolean? = null
}
