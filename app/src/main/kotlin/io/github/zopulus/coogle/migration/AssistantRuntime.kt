// Derived from MiToverG422/ONextBox, commit 1ce6ad3559c9c6ba33f8d8179b1ede55198961e2. GPL-3.0. See LICENSE and NOTICE.txt.
package io.github.zopulus.coogle.migration

import android.annotation.SuppressLint
import android.app.ActivityManager
import android.content.ComponentName
import android.content.Context
import android.os.Process
import android.os.UserHandle
import android.provider.Settings
import java.util.concurrent.ConcurrentHashMap
import java.lang.reflect.Field

@SuppressLint("StaticFieldLeak")
internal object AssistantRuntime {
    private const val TAG = "Assistant"
    const val SYSTEM_PACKAGE = "system"
    const val SYSTEM_UI_PACKAGE = "com.android.systemui"
    const val LAUNCHER_PACKAGE = "com.android.launcher"
    const val SETTINGS_PACKAGE = "com.android.settings"
    const val GOOGLE_APP_PACKAGE = "com.google.android.googlequicksearchbox"
    const val GOOGLE_ASSISTANT_APP_FEATURE =
        "com.android.systemui.google_assistant_supported"
    const val CONTEXTUAL_SEARCH_SYSTEM_FEATURE =
        "com.google.android.feature.CONTEXTUAL_SEARCH"
    const val CONTEXTUAL_SEARCH_LIVE_TRANSLATE_FEATURE =
        "com.google.android.feature.CONTEXTUAL_SEARCH_LIVE_TRANSLATE"
    const val BREENO_SPEECH_FEATURE = "oplus.software.speech_assist_for_breeno"
    const val SECURE_ASSISTANT = "assistant"
    const val SECURE_VOICE_INTERACTION_SERVICE = "voice_interaction_service"
    const val SECURE_DISABLE_GOOGLE_ASSIST_POWER_WAKEUP =
        "disable_google_asssist_power_wakeup"
    const val SYSTEM_QUICK_TURN_ON_VOICE_ASSISTANT =
        "quick_turn_on_voice_assistant"
    const val SECURE_ASSISTANT_TUTORIAL_STARTED = "op_assist_started"
    private const val SECURE_GESTURE_CIRCLE_TO_SEARCH_ENABLED =
        "circle_to_search_enable_navi"
    private const val SECURE_GESTURE_CORNER_ASSISTANT_ENABLED =
        "circle_to_search_corner_assist_enable_navi"
    const val ASSISTANT_ROLE = "android.app.role.ASSISTANT"
    const val VOICE_INTERACTION_SERVICE_ACTION =
        "android.service.voice.VoiceInteractionService"
    const val BIND_VOICE_INTERACTION_PERMISSION =
        "android.permission.BIND_VOICE_INTERACTION"
    const val INVOCATION_TYPE_GESTURE_CORNER_ASSISTANT = 1
    const val INVOCATION_TYPE_POWER_BUTTON_LONG_PRESS = 6
    const val INVOCATION_TYPE_CIRCLE_TO_SEARCH = 8
    const val INVOCATION_TYPE_CIRCLE_TO_SEARCH_ALTERNATE = 1000
    private val contextFieldCache = ConcurrentHashMap<Class<*>, Field>()
    fun findContext(source: Any?): Context? {
        val direct = source as? Context
        if (direct != null) return direct
        if (source != null) {
            contextFieldCache[source.javaClass]?.let { field ->
                (runCatching { field.get(source) }.getOrNull() as? Context)?.let { return it }
            }
        }
        return findFieldValue(source, Context::class.java) ?: findSystemContext()
    }
    private fun <T> findFieldValue(source: Any?, type: Class<T>, depth: Int = 0): T? {
        if (source == null || depth > 2) return null
        val cls = source.javaClass
        var current: Class<*>? = cls
        while (current != null) {
            for (field in current.declaredFields) {
                val value = runCatching {
                    field.isAccessible = true
                    field.get(source)
                }.getOrNull()
                if (type.isInstance(value)) {
                    if (depth == 0 && type == Context::class.java) contextFieldCache[cls] = field
                    return type.cast(value)
                }
                if (field.name == "this$0") {
                    findFieldValue(value, type, depth + 1)?.let { return it }
                }
            }
            current = current.superclass
        }
        return null
    }
    private class ActivityThreadApi {
        private val cls = Class.forName("android.app.ActivityThread")
        val currentActivityThread = cls.getMethod("currentActivityThread")
        val getSystemContext = cls.getMethod("getSystemContext")
    }
    private val activityThreadApi by lazy { runCatching { ActivityThreadApi() }.getOrNull() }

    fun findSystemContext(): Context? {
        systemContext?.let { return it }
        val api = activityThreadApi ?: return null
        return runCatching {
            val thread = api.currentActivityThread.invoke(null) ?: return@runCatching null
            api.getSystemContext.invoke(thread) as? Context
        }.onSuccess { context ->
            if (context != null) systemContext = context
        }.getOrNull()
    }
    fun resolveDefaultAssistant(context: Context): ComponentName? {
        val resolver = context.contentResolver
        val assistComponent = Settings.Secure.getString(resolver, SECURE_ASSISTANT)
            ?.takeIf(String::isNotBlank)
            ?.let(ComponentName::unflattenFromString)
        val voiceInteractionComponent = Settings.Secure.getString(
            resolver,
            SECURE_VOICE_INTERACTION_SERVICE,
        )
            ?.takeIf(String::isNotBlank)
            ?.let(ComponentName::unflattenFromString)
        return assistComponent ?: voiceInteractionComponent
    }
    fun isGestureCircleToSearchEnabled(context: Context?): Boolean {
        context ?: return false
        return Settings.Secure.getInt(
            context.contentResolver,
            SECURE_GESTURE_CIRCLE_TO_SEARCH_ENABLED,
            1,
        ) == 1
    }
    fun isGestureCornerAssistantEnabled(context: Context?): Boolean {
        context ?: return false
        return Settings.Secure.getInt(
            context.contentResolver,
            SECURE_GESTURE_CORNER_ASSISTANT_ENABLED,
            1,
        ) == 1
    }
    private val getCurrentUserMethod by lazy {
        runCatching {
            ActivityManager::class.java.getDeclaredMethod("getCurrentUser").apply { isAccessible = true }
        }.getOrNull()
    }
    fun resolveCurrentUserId(): Int {
        return runCatching {
            getCurrentUserMethod?.invoke(null) as? Int
        }.getOrNull() ?: (Process.myUid() / 100_000)
    }
    private val userHandleGetIdentifier by lazy {
        runCatching {
            UserHandle::class.java.getMethod("getIdentifier")
        }.getOrNull()
    }
    private val userIdExtractors = ConcurrentHashMap<Class<*>, (Any) -> Int?>()
    fun extractUserId(value: Any?): Int? {
        if (value == null) return null
        if (value is UserHandle) {
            return runCatching { userHandleGetIdentifier?.invoke(value) as? Int }.getOrNull()
        }
        val extractor = userIdExtractors.computeIfAbsent(value.javaClass) { cls ->
            for (methodName in arrayOf("getUserIdentifier", "getIdentifier")) {
                val direct = cls.methods.firstOrNull {
                    it.name == methodName && it.parameterCount == 0 &&
                        (it.returnType == Int::class.javaPrimitiveType || it.returnType == Int::class.javaObjectType)
                }
                if (direct != null) {
                    return@computeIfAbsent { target -> runCatching { direct.invoke(target) as? Int }.getOrNull() }
                }
            }
            val handleGetter = cls.methods.firstOrNull {
                it.name == "getUserHandle" && it.parameterCount == 0 && UserHandle::class.java.isAssignableFrom(it.returnType)
            }
            if (handleGetter != null) {
                return@computeIfAbsent { target ->
                    runCatching {
                        val handle = handleGetter.invoke(target) as? UserHandle ?: return@runCatching null
                        userHandleGetIdentifier?.invoke(handle) as? Int
                    }.getOrNull()
                }
            }
            return@computeIfAbsent { null }
        }
        return extractor(value)
    }
    fun log(message: String, throwable: Throwable? = null) {
        HookLog.i(TAG, message, throwable)
    }
    private data class ClassHookKey(val target: Class<*>, val group: String)
    private val hookedClasses = ConcurrentHashMap.newKeySet<ClassHookKey>()
    fun markClassHooked(cls: Class<*>, group: String): Boolean = hookedClasses.add(ClassHookKey(cls, group))
    fun unmarkClassHooked(cls: Class<*>, group: String) { hookedClasses.remove(ClassHookKey(cls, group)) }

    val installedHooks = ConcurrentHashMap.newKeySet<String>()
    @Volatile
    var systemContext: Context? = null
}
