// Derived from MiToverG422/ONextBox, commit 1ce6ad3559c9c6ba33f8d8179b1ede55198961e2. GPL-3.0. See LICENSE and NOTICE.txt.
package io.github.zopulus.coogle.migration

import android.app.role.RoleManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Binder
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ForkJoinPool
import io.github.zopulus.coogle.migration.compat.ModernHookBridge as XposedBridge
import io.github.zopulus.coogle.migration.compat.ModernReflect as XposedHelpers
import io.github.zopulus.coogle.migration.AssistantRuntime.SECURE_ASSISTANT
import io.github.zopulus.coogle.migration.AssistantRuntime.SECURE_VOICE_INTERACTION_SERVICE
import io.github.zopulus.coogle.migration.AssistantRuntime.ASSISTANT_ROLE
import io.github.zopulus.coogle.migration.AssistantRuntime.VOICE_INTERACTION_SERVICE_ACTION
import io.github.zopulus.coogle.migration.AssistantRuntime.BIND_VOICE_INTERACTION_PERMISSION
import io.github.zopulus.coogle.migration.AssistantRuntime.findContext
import io.github.zopulus.coogle.migration.AssistantRuntime.resolveCurrentUserId
import io.github.zopulus.coogle.migration.AssistantRuntime.extractUserId
import io.github.zopulus.coogle.migration.AssistantRuntime.log
import io.github.zopulus.coogle.migration.AssistantRuntime.installedHooks
import io.github.zopulus.coogle.migration.AssistantRuntime.systemContext

internal object AssistantVoiceHooks {
    private val roleHandler by lazy { Handler(Looper.getMainLooper()) }
    private val roleReconciliationTokens = ConcurrentHashMap<Int, Any>()

    /** Assistant-role and voice-service synchronization. */
    fun hookVoiceInteractionServiceRepair(
        packageName: String,
        classLoader: ClassLoader,
    ) {
        val cls = XposedHelpers.findClassIfExists(
            "com.android.server.voiceinteraction.VoiceInteractionManagerService\$" +
                "VoiceInteractionManagerServiceStub",
            classLoader,
        )
        if (cls != null) {
            hookNativeAssistantSessionRecovery(packageName, cls, classLoader)
            hookVoiceServiceStart(packageName, cls)
        }
        hookVoiceServiceUnlock(packageName, classLoader)
        hookAssistantRoleChanges(packageName, classLoader)
    }
    private fun hookVoiceServiceStart(packageName: String, cls: Class<*>) {
        val key = "$packageName:voice-interaction-service-repair:${cls.name}"
        if (!installedHooks.add(key)) return
        runCatching {
            XposedBridge.hookAllInterceptors(cls, "systemRunning") { chain ->
                val result = chain.proceed()
                voiceInteractionManagerStub = chain.thisObject
                val context = systemContext ?: findContext(chain.thisObject) ?: return@hookAllInterceptors result
                val userId = resolveCurrentUserId()
                reconcileAssistantRoleState(context, userId)
                scheduleAssistantRoleReconciliation(context, userId)
                result
            }
            log("Hooked C17 voice-interaction service restoration")
        }.onFailure {
            installedHooks.remove(key)
            log("Failed to hook C17 voice-interaction service restoration", it)
        }

    }
    private fun hookVoiceServiceUnlock(packageName: String, classLoader: ClassLoader) {
        val serviceClass = XposedHelpers.findClassIfExists(
            "com.android.server.voiceinteraction.VoiceInteractionManagerService",
            classLoader,
        ) ?: return
        val unlockKey = "$packageName:voice-interaction-service-user-unlock"
        if (!installedHooks.add(unlockKey)) return
        runCatching {
            XposedBridge.hookAllInterceptors(serviceClass, "onUserUnlocking") { chain ->
                val result = chain.proceed()
                val context = systemContext ?: findContext(chain.thisObject) ?: return@hookAllInterceptors result
                val userId = extractUserId(chain.args.firstOrNull()) ?: resolveCurrentUserId()
                reconcileAssistantRoleState(context, userId)
                scheduleAssistantRoleReconciliation(context, userId)
                result
            }
        }.onFailure {
            installedHooks.remove(unlockKey)
            log("Failed to restore the voice-interaction service after user unlock", it)
        }

    }
    private fun hookAssistantRoleChanges(packageName: String, classLoader: ClassLoader) {
        val roleObserverClass = XposedHelpers.findClassIfExists(
            "com.android.server.voiceinteraction.VoiceInteractionManagerService\$" +
                "VoiceInteractionManagerServiceStub\$RoleObserver",
            classLoader,
        ) ?: return
        val roleKey = "$packageName:assistant-role-reconciliation"
        if (!installedHooks.add(roleKey)) return
        runCatching {
            XposedBridge.hookAllInterceptors(roleObserverClass, "onRoleHoldersChanged") { chain ->
                val result = chain.proceed()
                if (chain.args.firstOrNull() == ASSISTANT_ROLE) {
                    val context = systemContext ?: findContext(chain.thisObject)
                    if (context != null) {
                        val userId = extractUserId(chain.args.getOrNull(1)) ?: resolveCurrentUserId()
                        reconcileAssistantRoleState(context, userId)
                        scheduleAssistantRoleReconciliation(context, userId)
                    }
                }
                result
            }
            log("Hooked the C17 Assistant Role state reconciliation")
        }.onFailure {
            installedHooks.remove(roleKey)
            log("Failed to hook the C17 Assistant Role state reconciliation", it)
        }
    }
    private fun hookNativeAssistantSessionRecovery(
        packageName: String,
        cls: Class<*>,
        classLoader: ClassLoader,
    ) {
        val key = "$packageName:native-assistant-session-recovery"
        if (!installedHooks.add(key)) return
        runCatching {
            XposedBridge.atomic {
                val showMethods = cls.declaredMethods.filter {
                    it.name == "showSessionForActiveService" && it.parameterTypes.size == 5
                }
                check(showMethods.isNotEmpty()) { "Native assistant show method not found" }
                showMethods.forEach { method ->
                    XposedBridge.hookInterceptor(method) { chain ->
                        val stub = chain.thisObject ?: return@hookInterceptor chain.proceed()
                        val args = chain.args.toTypedArray()
                        NativeAssistantSessionRecovery.prepare(stub, method, args)
                        val callback = args.getOrNull(3)
                        try {
                            val result = if (callback !== chain.getArg(3)) chain.proceed(args) else chain.proceed()
                            NativeAssistantSessionRecovery.finishRequest(callback, result == true, null)
                            result
                        } catch (error: Throwable) {
                            NativeAssistantSessionRecovery.finishRequest(callback, false, error)
                            throw error
                        }
                    }
                }
                val implClass = XposedHelpers.findClass(
                    "com.android.server.voiceinteraction.VoiceInteractionManagerServiceImpl",
                    classLoader,
                )
                XposedBridge.hookAllInterceptors(implClass, "showSessionLocked") { chain ->
                    chain.thisObject?.let { impl ->
                        runCatching {
                            NativeAssistantSessionRecovery.prepareCornerSession(impl, chain.args.firstOrNull() as? Bundle)
                        }.onFailure { log("Failed to prepare corner assistant session", it) }
                    }
                    chain.proceed()
                }
                listOf("hideCurrentSession", "hideSessionFromSession", "finish").forEach { name ->
                    XposedBridge.hookAllInterceptors(cls, name) { chain ->
                        if (name == "hideCurrentSession") {
                            NativeAssistantSessionRecovery.cancel()
                        } else {
                            chain.thisObject?.let { stub ->
                                NativeAssistantSessionRecovery.cancelSession(stub, chain.args.firstOrNull())
                            }
                        }
                        chain.proceed()
                    }
                }
                log("Hooked native Google assistant session timeout recovery")
            }
        }.onFailure {
            installedHooks.remove(key)
            log("Failed to hook native assistant session recovery", it)
        }
    }
    private class RoleReflection {
        val userHandleClass: Class<*> = Class.forName("android.os.UserHandle")
        val userHandleOf = userHandleClass.getMethod("of", Integer.TYPE)
        val createContextAsUser = Context::class.java.getMethod("createContextAsUser", userHandleClass, Integer.TYPE)
        val getRoleHoldersAsUser = RoleManager::class.java.getMethod("getRoleHoldersAsUser", String::class.java, userHandleClass)
        val voiceInfoClass: Class<*> = Class.forName("android.service.voice.VoiceInteractionServiceInfo")
        val voiceInfoConstructor = voiceInfoClass.getConstructor(
            android.content.pm.PackageManager::class.java,
            android.content.pm.ServiceInfo::class.java,
        )
        val supportsAssist = voiceInfoClass.getMethod("getSupportsAssist")
        val recognitionService = voiceInfoClass.getMethod("getRecognitionService")
    }
    private val roleReflection by lazy { RoleReflection() }

    fun contextForUser(context: Context, userId: Int): Context {
        val ref = roleReflection
        val user = ref.userHandleOf.invoke(null, userId)
        return ref.createContextAsUser.invoke(context, user, 0) as Context
    }

    private fun reconcileAssistantRoleState(context: Context, userId: Int, generation: Any? = null): Boolean {
        val token = Binder.clearCallingIdentity()
        return runCatching {
            val ref = roleReflection
            val user = ref.userHandleOf.invoke(null, userId)
            val userContext = ref.createContextAsUser.invoke(context, user, 0) as Context
            val roleManager = context.getSystemService(RoleManager::class.java)
                ?: return@runCatching false
            if (!roleManager.isRoleAvailable(ASSISTANT_ROLE)) return@runCatching false

            @Suppress("UNCHECKED_CAST")
            val holders = ref.getRoleHoldersAsUser
                .invoke(roleManager, ASSISTANT_ROLE, user) as? List<String>
                ?: emptyList()
            val target = if (holders.isEmpty()) {
                AssistantSecureState("", "")
            } else {
                resolveRoleAssistantState(userContext, holders.first())
                    ?: return@runCatching false
            }

            val resolver = userContext.contentResolver
            val oldAssistant = Settings.Secure.getString(resolver, SECURE_ASSISTANT).orEmpty()
            val oldVoiceService = Settings.Secure.getString(
                resolver,
                SECURE_VOICE_INTERACTION_SERVICE,
            ).orEmpty()
            if (oldAssistant == target.assistant && oldVoiceService == target.voiceInteractionService)
                return@runCatching true
            // A delayed lookup may finish after a different assistant has been selected.
            if (generation != null && (roleReconciliationTokens[userId] !== generation ||
                    ref.getRoleHoldersAsUser.invoke(roleManager, ASSISTANT_ROLE, user) != holders))
                return@runCatching false
            val assistantWritten = oldAssistant == target.assistant || Settings.Secure.putString(
                resolver,
                SECURE_ASSISTANT,
                target.assistant,
            )
            val voiceWritten = oldVoiceService == target.voiceInteractionService ||
                Settings.Secure.putString(
                    resolver,
                    SECURE_VOICE_INTERACTION_SERVICE,
                    target.voiceInteractionService,
                )
            if (assistantWritten && voiceWritten) {
                log("Reconciled Assistant Role for user $userId")
            }
            assistantWritten && voiceWritten
        }.onFailure {
            log("Failed to reconcile the C17 Assistant Role state for user $userId", it)
        }.also {
            Binder.restoreCallingIdentity(token)
        }.getOrDefault(false)
    }
    private fun scheduleAssistantRoleReconciliation(context: Context, userId: Int) {
        val token = Any()
        roleReconciliationTokens.put(userId, token)?.let { roleHandler.removeCallbacksAndMessages(it) }
        // Keep the final check for late OEM writes, even after an early success.
        // After the first successful recheck, omit only the intermediate retries.
        val settled = java.util.concurrent.atomic.AtomicBoolean()
        for (delayMs in longArrayOf(1_000, 5_000, 15_000, 30_000)) {
            val last = delayMs == 30_000L
            roleHandler.postDelayed({
                if (roleReconciliationTokens[userId] !== token || (!last && settled.get())) return@postDelayed
                ForkJoinPool.commonPool().execute {
                    if (roleReconciliationTokens[userId] !== token) return@execute
                    if (reconcileAssistantRoleState(context, userId, token)) settled.set(true)
                    if (last) roleReconciliationTokens.remove(userId, token)
                }
            }, token, delayMs)
        }
    }
    private fun resolveRoleAssistantState(
        userContext: Context,
        packageName: String,
    ): AssistantSecureState? {
        val packageManager = userContext.packageManager
        val serviceQueryFlags = 0x000C0080 // GET_META_DATA + both direct-boot modes.
        val services = packageManager.queryIntentServices(
            Intent(VOICE_INTERACTION_SERVICE_ACTION).setPackage(packageName),
            serviceQueryFlags,
        )
        services.forEach { resolveInfo ->
            val serviceInfo = resolveInfo.serviceInfo ?: return@forEach
            if (serviceInfo.permission != BIND_VOICE_INTERACTION_PERMISSION) return@forEach
            val capability = inspectVoiceInteractionService(packageManager, serviceInfo)
                ?: return@forEach
            if (!capability.supportsAssist) return@forEach

            // Match C17/AOSP RoleObserver exactly: a supports-assist service without a declared
            // RecognitionService is cleared to avoid a boot loop on older service implementations.
            val component = if (capability.hasRecognitionService) {
                ComponentName(serviceInfo.packageName, serviceInfo.name).flattenToShortString()
            } else {
                ""
            }
            return AssistantSecureState(component, component)
        }

        val activity = packageManager.queryIntentActivities(
            Intent(Intent.ACTION_ASSIST).setPackage(packageName),
            0x000D0000, // MATCH_DEFAULT_ONLY + both direct-boot modes.
        ).firstOrNull()?.activityInfo ?: return null
        return AssistantSecureState(
            assistant = ComponentName(activity.packageName, activity.name).flattenToShortString(),
            voiceInteractionService = "",
        )
    }
    private fun inspectVoiceInteractionService(
        packageManager: android.content.pm.PackageManager,
        serviceInfo: android.content.pm.ServiceInfo,
    ): VoiceInteractionCapability? {
        return runCatching {
            val ref = roleReflection
            val info = ref.voiceInfoConstructor.newInstance(packageManager, serviceInfo)
            VoiceInteractionCapability(
                supportsAssist = ref.supportsAssist.invoke(info) == true,
                hasRecognitionService = ref.recognitionService.invoke(info) != null,
            )
        }.onFailure {
            log("Failed to inspect ${serviceInfo.packageName}/${serviceInfo.name}", it)
        }.getOrNull()
    }
    /** Refresh the active assistant binding. */
    fun refreshLiveAssistantBinding(context: Context, userId: Int) {
        roleHandler.post {
            reconcileAssistantRoleState(context, userId)
            val stub = voiceInteractionManagerStub
            if (stub == null) {
                log("Skipped live Assistant Role refresh because VIMS is not ready")
                return@post
            }
            runCatching {
                XposedHelpers.findMethodExact(
                    stub.javaClass,
                    "switchImplementationIfNeeded",
                    arrayOf(Boolean::class.javaPrimitiveType!!),
                ).invoke(stub, true)
                log("Refreshed the live C17 Assistant Role binding for user $userId")
            }.onFailure {
                log("Failed to refresh the live C17 Assistant Role binding for user $userId", it)
            }
        }
    }
    @Volatile
    private var voiceInteractionManagerStub: Any? = null
    private data class AssistantSecureState(
        val assistant: String,
        val voiceInteractionService: String,
    )
    private data class VoiceInteractionCapability(
        val supportsAssist: Boolean,
        val hasRecognitionService: Boolean,
    )
}
