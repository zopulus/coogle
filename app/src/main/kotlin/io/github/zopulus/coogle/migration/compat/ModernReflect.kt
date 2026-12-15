// Derived from MiToverG422/ONextBox, commit 1ce6ad3559c9c6ba33f8d8179b1ede55198961e2. GPL-3.0. See LICENSE and NOTICE.txt.
package io.github.zopulus.coogle.migration.compat

import java.lang.ref.WeakReference
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.util.ArrayDeque
import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.ConcurrentHashMap

/** Reflection helpers required by ONextBox hook targets, with no legacy API dependency. */
internal object ModernReflect {
    private data class MethodSignature(
        val methodName: String,
        val parameterTypes: List<Class<*>>,
    )

    private val fieldCache =
        Collections.synchronizedMap(WeakHashMap<Class<*>, ConcurrentHashMap<String, WeakReference<Field>>>())
    private val methodCache =
        Collections.synchronizedMap(WeakHashMap<Class<*>, ConcurrentHashMap<MethodSignature, WeakReference<Method>>>())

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
        val lookupSig = MethodSignature(methodName, parameterTypes.asList())
        methodCache[targetClass]?.get(lookupSig)?.get()?.let { return it }

        val interfacesQueue = ArrayDeque<Class<*>>()
        val visitedInterfaces = HashSet<Class<*>>()
        var current: Class<*>? = targetClass
        var resolved: Method? = null
        while (current != null && resolved == null) {
            resolved = runCatching { current.getDeclaredMethod(methodName, *parameterTypes) }.getOrNull()
            if (resolved == null) {
                for (iface in current.interfaces) {
                    if (visitedInterfaces.add(iface)) interfacesQueue.addLast(iface)
                }
                current = current.superclass
            }
        }
        while (resolved == null && interfacesQueue.isNotEmpty()) {
            val iface = interfacesQueue.removeFirst()
            resolved = runCatching { iface.getDeclaredMethod(methodName, *parameterTypes) }.getOrNull()
            if (resolved == null) {
                for (superIface in iface.interfaces) {
                    if (visitedInterfaces.add(superIface)) interfacesQueue.addLast(superIface)
                }
            }
        }
        if (resolved != null) {
            resolved.isAccessible = true
            val perClass = synchronized(methodCache) {
                methodCache.getOrPut(targetClass) { ConcurrentHashMap() }
            }
            val cachedSig = MethodSignature(methodName, parameterTypes.toList())
            perClass[cachedSig] = WeakReference(resolved)
            return resolved
        }
        throw NoSuchMethodException(
            "${targetClass.name}#$methodName(${parameterTypes.joinToString { it.name }})"
        )
    }

    @JvmStatic
    @Throws(NoSuchFieldException::class)
    fun findField(targetClass: Class<*>, fieldName: String): Field {
        fieldCache[targetClass]?.get(fieldName)?.get()?.let { return it }
        var current: Class<*>? = targetClass
        while (current != null) {
            runCatching { current.getDeclaredField(fieldName) }
                .getOrNull()
                ?.let { field ->
                    field.isAccessible = true
                    val perClass = synchronized(fieldCache) {
                        fieldCache.getOrPut(targetClass) { ConcurrentHashMap() }
                    }
                    perClass[fieldName] = WeakReference(field)
                    return field
                }
            current = current.superclass
        }
        throw NoSuchFieldException("${targetClass.name}#$fieldName")
    }
}

