// Derived from MiToverG422/ONextBox, commit 1ce6ad3559c9c6ba33f8d8179b1ede55198961e2. GPL-3.0. See LICENSE and NOTICE.txt.
package io.github.zopulus.coogle.migration.compat

import java.lang.reflect.Field
import java.lang.reflect.Method
import java.util.concurrent.ConcurrentHashMap

/** Reflection helpers required by ONextBox hook targets, with no legacy API dependency. */
internal object ModernReflect {
    private data class FieldKey(val targetClass: Class<*>, val fieldName: String)
    private data class MethodKey(
        val targetClass: Class<*>,
        val methodName: String,
        val parameterTypes: List<Class<*>>,
    )

    private val fieldCache = ConcurrentHashMap<FieldKey, Field>()
    private val methodCache = ConcurrentHashMap<MethodKey, Method>()

    fun findClassIfExists(name: String, classLoader: ClassLoader?): Class<*>? =
        runCatching { findClass(name, classLoader) }.getOrNull()

    @JvmStatic
    @Throws(ClassNotFoundException::class)
    fun findClass(name: String, classLoader: ClassLoader?): Class<*> =
        Class.forName(name, false, classLoader)

    fun getObjectField(target: Any, fieldName: String): Any? =
        findField(target.javaClass, fieldName).get(target)

    internal fun findMethodExact(
        targetClass: Class<*>,
        methodName: String,
        parameterTypes: Array<out Class<*>>,
    ): Method {
        val lookupKey = MethodKey(targetClass, methodName, parameterTypes.asList())
        methodCache[lookupKey]?.let { return it }
        var current: Class<*>? = targetClass
        while (current != null) {
            runCatching { current.getDeclaredMethod(methodName, *parameterTypes) }
                .getOrNull()
                ?.let { method ->
                    method.isAccessible = true
                    val cachedKey = MethodKey(targetClass, methodName, parameterTypes.toList())
                    return methodCache.putIfAbsent(cachedKey, method) ?: method
                }
            current = current.superclass
        }
        throw NoSuchMethodException(
            "${targetClass.name}#$methodName(${parameterTypes.joinToString { it.name }})"
        )
    }

    @JvmStatic
    @Throws(NoSuchFieldException::class)
    fun findField(targetClass: Class<*>, fieldName: String): Field {
        val key = FieldKey(targetClass, fieldName)
        fieldCache[key]?.let { return it }
        var current: Class<*>? = targetClass
        while (current != null) {
            runCatching { current.getDeclaredField(fieldName) }
                .getOrNull()
                ?.let { field ->
                    field.isAccessible = true
                    return fieldCache.putIfAbsent(key, field) ?: field
                }
            current = current.superclass
        }
        throw NoSuchFieldException("${targetClass.name}#$fieldName")
    }
}

