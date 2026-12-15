// Derived from MiToverG422/ONextBox, commit 1ce6ad3559c9c6ba33f8d8179b1ede55198961e2. GPL-3.0. See LICENSE and NOTICE.txt.
package io.github.zopulus.coogle.migration.compat

import android.util.Log
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import java.lang.reflect.Executable

/** Process-local API 102 module handle and transactional hook installation helpers. */
internal object ModernHookBridge {
    fun interface ThrowingRunnable {
        @Throws(Throwable::class)
        fun run()
    }

    @Volatile
    private var module: XposedModule? = null
    private val installingHandles = ThreadLocal<MutableList<XposedInterface.HookHandle>>()

    @JvmStatic
    fun attach(module: XposedModule) {
        this.module = module
    }

    @JvmStatic
    fun requireModule(): XposedModule = checkNotNull(module) {
        "Modern Xposed runtime is not attached"
    }

    /** Roll back an incomplete group; bookkeeping runs only during installation. */
    fun <T> atomic(block: () -> T): T {
        val parent = installingHandles.get()
        val handles = mutableListOf<XposedInterface.HookHandle>()
        installingHandles.set(handles)
        try {
            val result = block()
            parent?.addAll(handles)
            return result
        } catch (error: Throwable) {
            handles.asReversed().forEach { handle ->
                runCatching { handle.unhook() }.exceptionOrNull()?.let { failure ->
                    if (failure !== error) error.addSuppressed(failure)
                }
            }
            throw error
        } finally {
            if (parent == null) installingHandles.remove() else installingHandles.set(parent)
        }
    }

    @JvmStatic
    fun runAtomic(tag: String, errorMessage: String, action: ThrowingRunnable) {
        try {
            atomic { action.run() }
        } catch (failure: Throwable) {
            requireModule().log(Log.ERROR, tag, errorMessage, failure)
        }
    }

    @JvmStatic
    fun hookInterceptor(
        executable: Executable,
        callback: XposedInterface.Hooker,
    ): XposedInterface.HookHandle {
        executable.isAccessible = true
        return requireModule()
            .hook(executable)
            .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
            .intercept(callback)
            .also { installingHandles.get()?.add(it) }
    }

    fun hookAllInterceptors(
        hookClass: Class<*>,
        methodName: String,
        callback: XposedInterface.Hooker,
    ): Set<XposedInterface.HookHandle> = atomic {
        val methods = hookClass.declaredMethods.filter {
            it.name == methodName && !java.lang.reflect.Modifier.isAbstract(it.modifiers)
        }
        if (methods.isEmpty()) {
            throw NoSuchMethodException("${hookClass.name}#$methodName")
        }
        methods.mapTo(LinkedHashSet(methods.size)) { hookInterceptor(it, callback) }
    }
}
