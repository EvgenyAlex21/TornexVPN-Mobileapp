package app.tornex.vpn.engine

import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/**
 * gomobile generates package-private proxy classes (e.g. `Libbox$proxyTunOptions`,
 * `Libbox$proxyStringIterator`, `Libbox$proxyInterfaceUpdateListener`) for Go values that
 * implement public interfaces. Calling `target.javaClass.methods[..].invoke(..)` on them from
 * another package fails with IllegalAccessException, which previously prevented the TUN from
 * ever being created. This helper resolves the method on a public interface first and falls
 * back to setAccessible(true).
 */
internal object LibboxReflection {
    fun boxed(type: Class<*>): Class<*> = when (type) {
        java.lang.Boolean.TYPE -> java.lang.Boolean::class.java
        java.lang.Integer.TYPE -> java.lang.Integer::class.java
        java.lang.Long.TYPE -> java.lang.Long::class.java
        java.lang.Short.TYPE -> java.lang.Short::class.java
        java.lang.Byte.TYPE -> java.lang.Byte::class.java
        java.lang.Float.TYPE -> java.lang.Float::class.java
        java.lang.Double.TYPE -> java.lang.Double::class.java
        java.lang.Character.TYPE -> java.lang.Character::class.java
        else -> type
    }

    private fun allInterfaces(type: Class<*>?, out: MutableSet<Class<*>> = LinkedHashSet()): Set<Class<*>> {
        var current = type
        while (current != null) {
            for (iface in current.interfaces) {
                if (out.add(iface)) allInterfaces(iface, out)
            }
            current = current.superclass
        }
        return out
    }

    fun findMethod(
        target: Any,
        names: Collection<String>,
        args: Array<out Any?>,
        ignoreCase: Boolean = false
    ): Method? {
        val matching = target.javaClass.methods.filter { candidate ->
            names.any { it.equals(candidate.name, ignoreCase) } &&
                candidate.parameterCount == args.size &&
                candidate.parameterTypes.indices.all { index ->
                    val argument = args[index]
                    argument == null || boxed(candidate.parameterTypes[index]).isAssignableFrom(argument.javaClass)
                }
        }
        if (matching.isEmpty()) return null
        matching.firstOrNull { Modifier.isPublic(it.declaringClass.modifiers) }?.let { return it }
        val interfaces = allInterfaces(target.javaClass).filter { Modifier.isPublic(it.modifiers) }
        for (candidate in matching) {
            for (iface in interfaces) {
                runCatching { iface.getMethod(candidate.name, *candidate.parameterTypes) }
                    .getOrNull()?.let { return it }
            }
        }
        val fallback = matching.first()
        runCatching { fallback.isAccessible = true }
        return fallback
    }

    /** Invokes the first matching method; throws IllegalStateException when absent. */
    fun invoke(target: Any, names: List<String>, vararg args: Any?, ignoreCase: Boolean = false): Any? {
        val method = findMethod(target, names, args, ignoreCase)
            ?: throw IllegalStateException("В libbox отсутствует метод ${names.first()}")
        return try {
            method.invoke(target, *args)
        } catch (error: InvocationTargetException) {
            throw IllegalStateException("Вызов libbox ${names.first()} завершился ошибкой", error.targetException)
        }
    }

    /** Like [invoke] but returns null instead of throwing when the method does not exist. */
    fun invokeOrNull(target: Any, names: List<String>, vararg args: Any?): Any? {
        val method = findMethod(target, names, args) ?: return null
        return try {
            method.invoke(target, *args)
        } catch (error: InvocationTargetException) {
            throw IllegalStateException("Вызов libbox ${names.first()} завершился ошибкой", error.targetException)
        }
    }
}
