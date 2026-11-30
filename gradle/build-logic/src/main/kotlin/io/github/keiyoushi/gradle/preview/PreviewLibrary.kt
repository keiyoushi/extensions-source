package io.github.keiyoushi.gradle.preview

import com.squareup.kotlinpoet.ClassName
import com.squareup.kotlinpoet.CodeBlock
import org.objectweb.asm.ClassReader
import org.objectweb.asm.Opcodes
import org.objectweb.asm.Type
import org.objectweb.asm.tree.AnnotationNode
import org.objectweb.asm.tree.ClassNode
import org.objectweb.asm.tree.MethodNode
import java.io.Closeable
import java.io.File
import java.util.zip.ZipFile
import kotlin.metadata.ClassKind
import kotlin.metadata.KmClass
import kotlin.metadata.KmClassifier
import kotlin.metadata.KmType
import kotlin.metadata.KmValueParameter
import kotlin.metadata.MemberKind
import kotlin.metadata.Modality
import kotlin.metadata.isNullable
import kotlin.metadata.isSuspend
import kotlin.metadata.isVar
import kotlin.metadata.jvm.KotlinClassMetadata
import kotlin.metadata.jvm.Metadata
import kotlin.metadata.jvm.getterSignature
import kotlin.metadata.jvm.setterSignature
import kotlin.metadata.jvm.signature
import kotlin.metadata.kind
import kotlin.metadata.modality

class PreviewApiException(message: String) : RuntimeException(message)

/** Also in compiler/SourceProcessor.kt (PREVIEW_API). */
internal const val PREVIEW_API = "Leu/kanade/tachiyomi/annotations/PreviewApi;"

/** Package of everything generated for the preview API; relocated types are this plus their original name. */
internal const val GEN = "keiyoushi/preview/gen/"

/** Name of an extension's implementation of a member whose values the app sees converted (the app-facing one keeps the name). */
internal fun renamed(name: String) = "preview$$name"

internal fun relocated(name: String) = GEN + name

/** Object with the shims for calls to [owner]'s preview members. */
internal fun shimsClass(owner: String) = GEN + owner + "Shims"

/** Object with the app-facing halves of the members of [root] the extension implements; KSP's `$Preview` calls it by the same name (compiler/SourceProcessor.kt). */
internal fun overridesClass(root: String) = GEN + root + "Overrides"

/** Interface a class overriding the app class member [name] of [root] gets, so code holding an app type can reach its implementation. */
internal fun markerClass(root: String, name: String) = overridesClass(root) + "$" + name.replaceFirstChar { it.uppercase() }

/** The shim of [member] in [shimsClass] (overloads share the name). */
internal fun shimName(member: PreviewLibrary.Member) = member.method.name.replace("<init>", "new")

/** For an overridable [member], its absent value in [shimsClass], for `super` calls (the shim itself would reach the override). */
internal fun absentName(member: PreviewLibrary.Member) = "absent_" + shimName(member) + member.overload

/** Static flag in [shimsClass] telling whether the app has [member]. */
internal fun presenceField(member: PreviewLibrary.Member) = "has_" + shimName(member) + member.overload

internal fun MethodNode.annotations(): List<AnnotationNode> = visibleAnnotations.orEmpty() + invisibleAnnotations.orEmpty()

internal fun ClassNode.annotations(): List<AnnotationNode> = visibleAnnotations.orEmpty() + invisibleAnnotations.orEmpty()

internal val MethodNode.isStatic get() = access and Opcodes.ACC_STATIC != 0

/** Class files of the library classpath by internal name; the classes outside android.jar ([scanned]) are searched for `@PreviewApi`. */
internal class ClassPath(files: Collection<File>) : Closeable {
    private val zips = ArrayList<ZipFile>()
    private val entries = HashMap<String, () -> ByteArray>()
    private val nodes = HashMap<String, ClassNode?>()

    /** Classes outside android.jar, which is only used for lookups. */
    val scanned = ArrayList<String>()

    init {
        for (file in files) {
            val platform = file.name == "android.jar" || file.name == "core-lambda-stubs.jar"
            fun add(name: String, bytes: () -> ByteArray) {
                if (entries.putIfAbsent(name, bytes) == null && !platform) scanned += name
            }
            if (file.isDirectory) {
                file.walkTopDown().filter { it.isFile && it.name.endsWith(".class") }
                    .forEach { f -> add(f.relativeTo(file).invariantSeparatorsPath.removeSuffix(".class")) { f.readBytes() } }
            } else if (file.isFile) {
                val zip = ZipFile(file).also { zips += it }
                for (entry in zip.entries()) {
                    if (entry.isDirectory || !entry.name.endsWith(".class") || entry.name.startsWith("META-INF/")) continue
                    add(entry.name.removeSuffix(".class")) { zip.getInputStream(entry).use { it.readBytes() } }
                }
            }
        }
    }

    fun bytes(name: String): ByteArray? = entries[name]?.invoke()
        // The JDK's own classes, for hierarchy lookups when no android.jar is given (unit tests).
        ?: if (name.startsWith("java/")) Any::class.java.getResourceAsStream("/$name.class")?.use { it.readBytes() } else null

    fun node(name: String): ClassNode? = nodes.getOrPut(name) { bytes(name)?.let(::readClass) }

    override fun close() = zips.forEach { it.close() }
}

internal fun readClass(bytes: ByteArray) = ClassNode().also { ClassReader(bytes).accept(it, 0) }

/** Class hierarchy over the program classes (the ones being rewritten) and the library classpath. */
internal class Hierarchy(val library: ClassPath, private val program: Map<String, ClassNode> = emptyMap()) {
    fun node(name: String): ClassNode? = program[name] ?: library.node(name)

    fun isProgram(name: String) = name in program

    fun isInterface(name: String) = (node(name)?.access ?: 0) and Opcodes.ACC_INTERFACE != 0

    /** [name], its superclasses and all their interfaces, each once, nearest first. */
    fun supertypes(name: String): List<String> {
        val out = LinkedHashSet<String>()
        fun visit(n: String) {
            if (!out.add(n)) return
            val node = node(n) ?: return
            node.superName?.let(::visit)
            node.interfaces.forEach(::visit)
        }
        visit(name)
        return out.toList()
    }

    /** JVM method resolution (JVMS 5.4.3.3): the class declaring what a call to [owner].[name][desc] reaches. */
    fun resolveMethod(owner: String, name: String, desc: String): Pair<String, MethodNode>? {
        val all = supertypes(owner)
        val ordered = all.filterNot(::isInterface) + all.filter(::isInterface)
        for (c in ordered) node(c)?.methods?.firstOrNull { it.name == name && it.desc == desc }?.let { return c to it }
        return null
    }

    fun commonSuperClass(a: String, b: String): String {
        if (isInterface(a) || isInterface(b)) return "java/lang/Object"
        val chainA = supertypes(a)
        return supertypes(b).firstOrNull { it in chainA && !isInterface(it) } ?: "java/lang/Object"
    }
}

/**
 * What `@PreviewApi` marks on the library classpath: preview types (relocated into the extension), preview members of
 * the app's classes (called through shims) and the members the extension implements whose values need converting.
 * The core generator and the build pass read the same model, so they agree on every generated name.
 */
internal class PreviewLibrary(val classes: Hierarchy) {
    /** A preview member of an app class: a shim in [shimsClass] of [owner] stands in for calls to it. */
    class Member(val owner: String, val method: MethodNode, val kotlin: KotlinMember, val absent: Absent, val overload: String)

    /**
     * A member the extension may implement and the app or core calls: an open or abstract preview member of an app
     * class, or a method of a preview interface whose values need converting. When [converts] (preview types in its
     * Kotlin signature), the extension's implementation is named [renamed].
     */
    class Overridable(val owner: String, val method: MethodNode, val kotlin: KotlinMember, val root: String, val converts: Boolean, val sameDescriptor: Boolean) {
        /** The name of the extension's implementation. */
        val implementation get() = if (converts) renamed(method.name) else method.name
    }

    /** The Kotlin view of a JVM member: a function, constructor or property accessor. */
    class KotlinMember(
        val name: String,
        val kind: Kind,
        val parameters: List<Pair<String, KmType>>,
        val returnType: KmType?,
        val isSuspend: Boolean = false,
        /** Open or abstract: a class may override it. */
        val isOverridable: Boolean = false,
    ) {
        enum class Kind { FUNCTION, CONSTRUCTOR, GETTER, SETTER }
    }

    /** What a shim does on an app without the member. */
    sealed interface Absent {
        /** Returns [code] (`Unit` for Unit). */
        class Value(val code: CodeBlock) : Absent

        /** Calls the older constructor with this descriptor, passing the leading arguments. */
        class Fallback(val desc: String) : Absent

        /** No absent behaviour: a call to the member fails the build with [reason]. */
        class Missing(val reason: String) : Absent
    }

    /** Preview classes (annotated, and classes nested in them), by internal name. */
    val types: Set<String>

    /** Annotated objects whose functions are preview members (ImageDecoder): the app implements them, so they are called through shims, never copied. */
    val services: Set<String>

    val members = LinkedHashMap<String, Member>()

    val overridables = LinkedHashMap<String, Overridable>()

    init {
        val needle = "eu/kanade/tachiyomi/annotations/PreviewApi".toByteArray()
        val marked = classes.library.scanned.filter { classes.library.bytes(it)!!.contains(needle) }
        val annotated = marked.filter { name -> classes.node(name)!!.annotations().any { it.desc == PREVIEW_API } }.toSet()
        services = annotated.filterTo(HashSet()) { name ->
            val node = classes.node(name)!!
            node.fields.any { it.name == "INSTANCE" } && node.methods.any { m -> !m.isStatic && m.isPreview() }
        }
        types = classes.library.scanned.filterTo(HashSet()) { name ->
            name !in services && (name in annotated || annotated.any { it !in services && name.startsWith("$it$") })
        }
        for (owner in marked) {
            if (owner in types) continue
            val node = classes.node(owner)!!
            val preview = node.methods.filter { !it.isStatic && it.isPreview() }
            for (method in preview) {
                val kotlin = kotlinMember(owner, method) ?: throw PreviewApiException("Preview API: no Kotlin declaration for ${display(owner)}.${method.name}${method.desc}")
                val overload = if (preview.count { it.name == method.name } > 1) "_" + preview.filter { it.name == method.name }.indexOf(method) else ""
                members[key(owner, method.name, method.desc)] = Member(owner, method, kotlin, absent(owner, node, method, kotlin), overload)
                if (kotlin.isOverridable && owner !in services) {
                    overridables[key(owner, method.name, method.desc)] = Overridable(owner, method, kotlin, rootOf(owner, method), kotlin.mentionsPreviewType(), mapDesc(method.desc) == method.desc)
                }
            }
        }
        for (type in types) {
            if (!classes.isInterface(type)) continue
            for (method in classes.node(type)!!.methods) {
                if (method.isStatic || method.name.startsWith("<")) continue
                val kotlin = kotlinMember(type, method) ?: continue
                if (kotlin.mentionsPreviewType()) overridables[key(type, method.name, method.desc)] = Overridable(type, method, kotlin, type, true, mapDesc(method.desc) == method.desc)
            }
        }
    }

    fun isType(name: String) = name in types

    fun member(owner: String, name: String, desc: String) = members[key(owner, name, desc)]

    fun overridable(owner: String, name: String, desc: String) = overridables[key(owner, name, desc)]

    /** The relocated name of a preview type; a service becomes Object, since old apps lack it. */
    fun map(name: String) = when (name) {
        in types -> relocated(name)
        in services -> "java/lang/Object"
        else -> name
    }

    fun mapDesc(desc: String): String = Type.getMethodType(desc).let { t ->
        Type.getMethodDescriptor(mapType(t.returnType), *t.argumentTypes.map(::mapType).toTypedArray())
    }

    private fun mapType(t: Type) = if (t.sort == Type.OBJECT) Type.getObjectType(map(t.internalName)) else t

    private fun MethodNode.isPreview() = annotations().any { it.desc == PREVIEW_API }

    private fun KotlinMember.mentionsPreviewType(): Boolean = (parameters.map { it.second } + listOfNotNull(returnType)).any(::mentionsPreviewType)

    fun mentionsPreviewType(type: KmType): Boolean = internalName(type)?.let(::isType) == true || type.arguments.any { a -> a.type?.let(::mentionsPreviewType) == true }

    /** The topmost app type declaring the member [owner] declares as [method] (Kotlin copies annotations onto bridges). */
    private fun rootOf(owner: String, method: MethodNode): String = classes.supertypes(owner).last { t ->
        classes.node(t)?.methods?.any { it.name == method.name && it.desc == method.desc && it.isPreview() } == true
    }

    fun kmClass(name: String): KmClass? {
        val values = classes.node(name)?.visibleAnnotations?.firstOrNull { it.desc == "Lkotlin/Metadata;" }?.values ?: return null
        val map = values.chunked(2).associate { (k, v) -> k as String to v }

        @Suppress("UNCHECKED_CAST")
        fun strings(key: String) = (map[key] as List<String>?)?.toTypedArray()
        val metadata = Metadata(
            kind = map["k"] as Int?,
            metadataVersion = (map["mv"] as List<*>?)?.map { it as Int }?.toIntArray(),
            data1 = strings("d1"),
            data2 = strings("d2"),
            extraString = map["xs"] as String?,
            packageName = map["pn"] as String?,
            extraInt = map["xi"] as Int?,
        )
        return (KotlinClassMetadata.readLenient(metadata) as? KotlinClassMetadata.Class)?.kmClass
    }

    /** The Kotlin declaration of [method], looked up in [owner] and, for bridges, its supertypes. */
    fun kotlinMember(owner: String, method: MethodNode): KotlinMember? {
        for (type in classes.supertypes(owner)) {
            val km = kmClass(type) ?: continue
            if (method.name == "<init>") {
                if (type != owner) return null
                val c = km.constructors.firstOrNull { it.signature?.descriptor == method.desc } ?: return null
                return KotlinMember("<init>", KotlinMember.Kind.CONSTRUCTOR, c.valueParameters.params(), null)
            }
            km.functions.firstOrNull { it.signature?.name == method.name && it.signature?.descriptor == method.desc }?.let { f ->
                return KotlinMember(f.name, KotlinMember.Kind.FUNCTION, f.valueParameters.params(), f.returnType, f.isSuspend, f.modality != Modality.FINAL)
            }
            for (p in km.properties) {
                if (p.getterSignature?.name == method.name && p.getterSignature?.descriptor == method.desc) {
                    return KotlinMember(p.name, KotlinMember.Kind.GETTER, emptyList(), p.returnType, isOverridable = p.modality != Modality.FINAL)
                }
                if (p.setterSignature?.name == method.name && p.setterSignature?.descriptor == method.desc) {
                    return KotlinMember(p.name, KotlinMember.Kind.SETTER, listOf((p.setterParameter?.name ?: "value") to p.returnType), null, isOverridable = p.modality != Modality.FINAL)
                }
            }
        }
        return null
    }

    private fun List<KmValueParameter>.params() = map { it.name to it.type }

    /** The contract's absent value (CONTRIBUTING.md, "Preview API"). */
    private fun absent(owner: String, node: ClassNode, method: MethodNode, kotlin: KotlinMember): Absent {
        val member = "${display(owner)}.${kotlin.name}"
        if (kotlin.isSuspend) return Absent.Missing("calls the preview suspend function $member; calling preview suspend functions is not supported")
        if (kotlin.kind == KotlinMember.Kind.CONSTRUCTOR) {
            val args = Type.getArgumentTypes(method.desc)
            val fallback = node.methods
                .filter { it.name == "<init>" && !it.isPreview() && it.access and Opcodes.ACC_PUBLIC != 0 }
                .filter { c -> Type.getArgumentTypes(c.desc).let { a -> a.size < args.size && a.indices.all { a[it] == args[it] } } }
                .maxByOrNull { Type.getArgumentTypes(it.desc).size }
                ?: return Absent.Missing("the preview constructor $member${method.desc} has no older constructor taking its leading parameters to fall back to")
            return Absent.Fallback(fallback.desc)
        }
        val type = kotlin.returnType ?: return Absent.Value(CodeBlock.of("Unit"))
        val name = internalName(type)
        if (type.isNullable) return Absent.Value(CodeBlock.of("null"))
        if (owner in services && name != "kotlin/Unit") return Absent.Value(CodeBlock.of("throw %T(%S)", ClassName("java.io", "IOException"), "not supported by this app"))
        val literal = method.annotations().first { it.desc == PREVIEW_API }.values?.chunked(2)?.firstOrNull { it[0] == "absent" }?.get(1) as String?
        val code = when (name) {
            "kotlin/Unit" -> "Unit"
            "kotlin/Boolean" -> "false"
            "kotlin/Int", "kotlin/Short", "kotlin/Byte" -> "0"
            "kotlin/Long" -> "0L"
            "kotlin/Float" -> "0f"
            "kotlin/Double" -> "0.0"
            "kotlin/collections/List", "kotlin/collections/Collection", "kotlin/collections/Iterable" -> "emptyList()"
            "kotlin/collections/Set" -> "emptySet()"
            "kotlin/collections/Map" -> "emptyMap()"
            "kotlin/String" -> return Absent.Value(CodeBlock.of("%S", literal.orEmpty()))
            else -> null
        }
        if (code != null) return Absent.Value(CodeBlock.of(code))
        if (name != null && name in types && kmClass(name)?.kind == ClassKind.ENUM_CLASS) {
            val constants = kmClass(name)!!.enumEntries
            if (literal in constants) return Absent.Value(CodeBlock.of("%T.%N", relocatedClassName(name), literal!!))
            return Absent.Missing("$member returns a non-null enum; its @PreviewApi(absent = ...) must name one of $constants")
        }
        if (name != null && name in types && kmClass(name)?.modality == Modality.SEALED) {
            val objects = objectCases(name)
            objects.firstOrNull { it.substringAfterLast('$') == literal }?.let { return Absent.Value(CodeBlock.of("%T", relocatedClassName(it))) }
            return Absent.Missing("$member returns a non-null sealed type; its @PreviewApi(absent = ...) must name one of its object cases ${objects.map { it.substringAfterLast('$') }}")
        }
        return Absent.Missing(
            "$member returns a non-null ${display(name ?: "type")}, which has no absent value; preview getters must be nullable, " +
                "a List/Set/Map, a String or enum with @PreviewApi(absent), or a primitive",
        )
    }

    /** The `object` cases of the sealed type [name], nested sealed types included. */
    private fun objectCases(name: String): List<String> = kmClass(name)!!.sealedSubclasses.map { it.replace('.', '$') }.flatMap { sub ->
        val km = kmClass(sub)!!
        when {
            km.modality == Modality.SEALED -> objectCases(sub)
            km.kind == ClassKind.OBJECT -> listOf(sub)
            else -> emptyList()
        }
    }

    /** Checks the preview types are ones the build can copy: immutable, not subclasses of app classes, sealed cases listed. */
    fun validate(): List<String> {
        val errors = ArrayList<String>()
        for (name in types) {
            val km = kmClass(name) ?: continue
            val node = classes.node(name)!!
            val superName = node.superName
            if (km.kind == ClassKind.CLASS && superName != null && superName != "java/lang/Object" && superName !in types) {
                errors += "preview type ${display(name)} extends the app class ${display(superName)}; preview subclasses of app classes are not supported"
            }
            km.properties.filter { it.isVar }.forEach { errors += "preview type ${display(name)} has the mutable property ${it.name}; preview value types must be immutable (val only)" }
            if (node.methods.any { it.throwsStub() }) errors += "preview type ${display(name)} has a method throwing \"Stub!\"; the lib must ship preview types with real bodies"
            val declared = km.functions.filter { it.kind == MemberKind.DECLARATION }
            if (km.kind != ClassKind.INTERFACE && declared.isNotEmpty()) {
                errors += "preview type ${display(name)} declares functions (${declared.joinToString { it.name }}); preview value types hold values only"
            }
            if (km.kind == ClassKind.INTERFACE && km.modality != Modality.SEALED && km.functions.any { it.modality != Modality.ABSTRACT }) {
                errors += "preview interface ${display(name)} has a function with a body; preview interfaces must be abstract"
            }
        }
        return errors
    }

    private fun MethodNode.throwsStub() = instructions.any { (it as? org.objectweb.asm.tree.LdcInsnNode)?.cst == "Stub!" }

    companion object {
        fun key(owner: String, name: String, desc: String) = "$owner.$name$desc"

        fun display(name: String) = name.replace('/', '.')

        /** The JVM internal name of a Kotlin type's class (`kotlin/collections/List` stays a Kotlin name), or null for type parameters. */
        fun internalName(type: KmType): String? = when (val c = type.classifier) {
            is KmClassifier.Class -> c.name.replace('.', '$')
            is KmClassifier.TypeAlias -> c.name.replace('.', '$')
            is KmClassifier.TypeParameter -> null
        }

        /** A Kotlin metadata or JVM internal name (`a/b/C$D`) as a ClassName. */
        fun className(name: String): ClassName {
            val parts = name.replace('.', '$')
            val pkg = parts.substringBeforeLast('/', "").replace('/', '.')
            val simple = parts.substringAfterLast('/').split('$')
            return ClassName(pkg, simple)
        }

        fun relocatedClassName(name: String) = className(relocated(name))
    }
}

private fun ByteArray.contains(needle: ByteArray): Boolean {
    outer@ for (i in 0..size - needle.size) {
        for (j in needle.indices) if (this[i + j] != needle[j]) continue@outer
        return true
    }
    return false
}
