package keiyoushi.preview

import java.lang.invoke.MethodType

/**
 * Answers whether the running app has a preview API member or type, for the code the build generates for
 * `@PreviewApi` declarations (CONTRIBUTING.md, "Preview API"). Extensions don't call this.
 *
 * The generated code keeps each answer in a static field, so a lookup runs once per process. Any failure, a
 * class the app lacks included, means "no".
 */
object PreviewSupport {
    /** Whether the app's class [owner] (binary name) has the public method or constructor (`<init>`) [name] with the JVM [descriptor]. */
    @JvmStatic
    fun hasMethod(owner: String, name: String, descriptor: String): Boolean = has {
        val loader = PreviewSupport::class.java.classLoader
        val type = MethodType.fromMethodDescriptorString(descriptor, loader)
        val cls = Class.forName(owner, false, loader)
        if (name == "<init>") {
            cls.getConstructor(*type.parameterArray())
        } else {
            check(cls.getMethod(name, *type.parameterArray()).returnType == type.returnType())
        }
    }

    /** Whether the app has every class in [names] (binary names). */
    @JvmStatic
    fun hasClasses(vararg names: String): Boolean = has {
        names.forEach { Class.forName(it, false, PreviewSupport::class.java.classLoader) }
    }

    private inline fun has(lookup: () -> Unit): Boolean = try {
        lookup()
        true
    } catch (_: Throwable) {
        false
    }
}
