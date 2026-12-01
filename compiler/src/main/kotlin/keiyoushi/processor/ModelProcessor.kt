package keiyoushi.processor

import com.google.devtools.ksp.KspExperimental
import com.google.devtools.ksp.getConstructors
import com.google.devtools.ksp.getDeclaredFunctions
import com.google.devtools.ksp.getDeclaredProperties
import com.google.devtools.ksp.processing.CodeGenerator
import com.google.devtools.ksp.processing.Dependencies
import com.google.devtools.ksp.processing.KSPLogger
import com.google.devtools.ksp.processing.Resolver
import com.google.devtools.ksp.processing.SymbolProcessor
import com.google.devtools.ksp.processing.SymbolProcessorEnvironment
import com.google.devtools.ksp.processing.SymbolProcessorProvider
import com.google.devtools.ksp.symbol.ClassKind
import com.google.devtools.ksp.symbol.KSAnnotated
import com.google.devtools.ksp.symbol.KSAnnotation
import com.google.devtools.ksp.symbol.KSClassDeclaration
import com.google.devtools.ksp.symbol.KSFunctionDeclaration
import com.google.devtools.ksp.symbol.KSPropertyDeclaration
import com.google.devtools.ksp.symbol.KSType
import com.google.devtools.ksp.symbol.Modifier
import com.squareup.kotlinpoet.AnnotationSpec
import com.squareup.kotlinpoet.ClassName
import com.squareup.kotlinpoet.CodeBlock
import com.squareup.kotlinpoet.FileSpec
import com.squareup.kotlinpoet.FunSpec
import com.squareup.kotlinpoet.KModifier
import com.squareup.kotlinpoet.LambdaTypeName
import com.squareup.kotlinpoet.MemberName
import com.squareup.kotlinpoet.ParameterSpec
import com.squareup.kotlinpoet.ParameterizedTypeName
import com.squareup.kotlinpoet.ParameterizedTypeName.Companion.parameterizedBy
import com.squareup.kotlinpoet.STAR
import com.squareup.kotlinpoet.PropertySpec
import com.squareup.kotlinpoet.TypeName
import com.squareup.kotlinpoet.TypeSpec
import com.squareup.kotlinpoet.asClassName
import com.squareup.kotlinpoet.joinToCode
import com.squareup.kotlinpoet.ksp.toClassName
import com.squareup.kotlinpoet.ksp.toTypeName
import com.squareup.kotlinpoet.ksp.writeTo

/** The stub's annotation; also in lint-rules/.../PreviewApiDetector.kt. */
internal const val PREVIEW_API = "eu.kanade.tachiyomi.annotations.PreviewApi"

/** Suffix of a core interface's bridge to the app's, which KSP's `$Preview` subclasses implement; also in SourceProcessor.kt. */
internal const val TO_APP = "ToApp"

/** Core's object with the app's support flags; SourceProcessor.kt reads the interface flags off it. */
internal val APP_SUPPORT = ClassName("keiyoushi.source.model", "AppSupport")

/** KSP option core/build.gradle.kts sets: only core gets the models. */
private const val MODELS_OPTION = "kei_models"

/** The stub packages read, and where core's copy of a declaration of each goes. */
private val CORE_PACKAGES = mapOf(
    "eu.kanade.tachiyomi.source.model" to "keiyoushi.source.model",
    "eu.kanade.tachiyomi.source" to "keiyoushi.source",
    "eu.kanade.tachiyomi.source.online" to "keiyoushi.source",
    "eu.kanade.tachiyomi.util" to "keiyoushi.utils",
    "tachiyomix.source" to "keiyoushi.source",
)

/**
 * The members the app calls on a source. Sources override them and nothing is generated: an app without them never
 * calls them. The preview types their signatures name (`Migration`) are used directly in the override. Any other
 * `@PreviewApi` member of these classes fails generation.
 */
private val APP_CALLED = setOf(
    "eu.kanade.tachiyomi.source.Source.language",
    "eu.kanade.tachiyomi.source.Source.getMigrations",
    "eu.kanade.tachiyomi.source.CatalogueSource.language",
    "eu.kanade.tachiyomi.source.online.HttpSource.getFullChapter",
)

/**
 * Members core's models have but convert by hand (core/.../LibConversions.kt, `toLibByHand`/`toCoreByHand`): the app
 * leaves url and title unset on a details-only manga, and the description and chapter name carry fallback text.
 * Members a model's hand-written `<Model>Extras` base declares (the legacy aliases) are its own and converted by hand too.
 */
private val BY_HAND = setOf(
    "eu.kanade.tachiyomi.source.model.SManga.url",
    "eu.kanade.tachiyomi.source.model.SManga.title",
    "eu.kanade.tachiyomi.source.model.SManga.description",
    "eu.kanade.tachiyomi.source.model.SChapter.name",
)

/** Default arguments of preview value types, which KSP can't read off a library; any default not listed fails generation. */
private val DEFAULTS = mapOf(
    "eu.kanade.tachiyomi.source.model.SChapter.Thumbnail.aspectRatio" to "1.0",
    "eu.kanade.tachiyomi.source.model.SManga.Rating.votes" to "null",
    "eu.kanade.tachiyomi.source.model.SManga.ExternalLink.language" to "null",
    "eu.kanade.tachiyomi.source.ResolvableSource.Resource.Manga.chapter" to "null",
)

/** JVM names of the Kotlin types the stub's preview signatures use; any other `kotlin.*` type fails generation. */
private val PRIMITIVES = mapOf("kotlin.Int" to "int", "kotlin.Long" to "long", "kotlin.Boolean" to "boolean", "kotlin.Double" to "double", "kotlin.Float" to "float")
private val BOXED = mapOf("kotlin.Int" to "java.lang.Integer", "kotlin.Long" to "java.lang.Long", "kotlin.Boolean" to "java.lang.Boolean", "kotlin.Double" to "java.lang.Double", "kotlin.Float" to "java.lang.Float")
private val KOTLIN_CLASSES = mapOf(
    "kotlin.String" to "java.lang.String",
    "kotlin.Any" to "java.lang.Object",
    "kotlin.collections.List" to "java.util.List",
    "kotlin.collections.Set" to "java.util.Set",
    "kotlin.collections.Map" to "java.util.Map",
    "kotlin.time.Instant" to "kotlin.time.Instant",
)

/**
 * Generates core's models and their conversions from the stub (CONTRIBUTING.md, "Preview API"):
 * - `keiyoushi.source.model.SManga`, `SChapter`, `Page`, with every member of the app's model, preview ones included,
 *   and the preview types nested as in the stub;
 * - `toLib()`/`toCore()`: plain members copied, a preview member only when [APP_SUPPORT] says the app has it, enum
 *   values by name and sealed cases one by one, so an app with fewer gets the absent value instead of a crash;
 * - [APP_SUPPORT], one flag per preview member, type and sealed case;
 * - core's copy of each preview interface a source implements, with its [TO_APP] bridge, and of each preview object.
 *
 * Every `@PreviewApi` declaration of the stub ends up generated or listed in [APP_SUPPORT]'s KDoc, or generation fails.
 */
@OptIn(KspExperimental::class)
class ModelProcessor(private val codeGenerator: CodeGenerator, private val options: Map<String, String>, private val logger: KSPLogger) : SymbolProcessor {
    private var done = false
    private val types = mutableMapOf<String, KSClassDeclaration>() // preview types by qualified name
    private val models = mutableMapOf<String, KSClassDeclaration>() // app models core copies
    private val direct = sortedSetOf<String>()
    private val covered = mutableSetOf<String>()
    private val marked = mutableSetOf<String>()
    private val support = TypeSpec.objectBuilder(APP_SUPPORT)
    private val flags = mutableSetOf<String>()
    private val owners = mutableSetOf<String>()
    private val repeated = mutableSetOf<String>()
    private val extras = mutableMapOf<String, KSClassDeclaration>() // model -> its hand-written Extras base

    override fun process(resolver: Resolver): List<KSAnnotated> {
        if (options[MODELS_OPTION] != "true" || done) return emptyList()
        done = true
        try {
            generate(resolver, CORE_PACKAGES.keys.flatMap { resolver.getDeclarationsFromPackage(it).filterIsInstance<KSClassDeclaration>().flatMap(::withNested).toList() })
        } catch (e: IllegalStateException) {
            logger.error(e.message ?: e.stackTraceToString())
        }
        return emptyList()
    }

    private fun generate(resolver: Resolver, classes: List<KSClassDeclaration>) {
        classes.filter { c -> generateSequence(c) { it.parentDeclaration as? KSClassDeclaration }.any { it.isPreview() } }.forEach { types[it.name()] = it }
        for (c in classes) {
            if (c.isPreview()) marked += c.name()
            c.getDeclaredProperties().filter { it.mark() != null }.forEach { marked += "${c.name()}.${it.simpleName.asString()}" }
            c.getDeclaredFunctions().filter { it.isPreview() }.forEach { marked += "${c.name()}.${it.simpleName.asString()}" }
        }
        for (name in APP_CALLED) {
            val owner = classes.firstOrNull { it.name() == name.substringBeforeLast('.') } ?: continue
            val member = owner.declarations.firstOrNull { it.simpleName.asString() == name.substringAfterLast('.') } ?: continue
            covered += name
            when (member) {
                is KSPropertyDeclaration -> collectDirect(member.type.resolve())
                is KSFunctionDeclaration -> (member.parameters.map { it.type } + listOfNotNull(member.returnType)).forEach { collectDirect(it.resolve()) }
            }
        }
        // Models: app classes whose preview members are all settable (SManga, SChapter, Page); not SMangaUpdate
        classes.filter { c -> c.name() !in types && c.getDeclaredProperties().filter { it.mark() != null }.let { m -> m.any() && m.all { it.isMutable } } }.forEach { models[it.name()] = it }
        for (model in models.values) resolver.getClassDeclarationByName(resolver.getKSNameFromString("${coreName(model).canonicalName}Extras"))?.let { extras[model.name()] = it }
        repeated += models.values.flatMap { m -> m.getDeclaredProperties().filter { it.mark() != null }.map { it.simpleName.asString() } }.groupingBy { it }.eachCount().filterValues { it > 1 }.keys
        val files = mutableListOf<FileSpec>()
        for (model in models.values) files += modelFile(model)
        files += conversionsFile()
        for (owner in classes.filter { it.name() !in types && it.name() !in models && it.getConstructors().any { c -> c.isPreview() } }) files += constructorFile(owner)
        for (root in types.values.filter { it.name() !in direct && (it.parentDeclaration as? KSClassDeclaration)?.name()?.let { p -> p in types || p in models } != true }) {
            files += when {
                root.classKind == ClassKind.OBJECT -> serviceFile(root)
                root.classKind == ClassKind.INTERFACE && Modifier.SEALED !in root.modifiers -> interfaceFile(root)
                else -> FileSpec.builder(coreName(root)).addType(mirror(root)).build()
            }
        }
        // Flags for preview members of classes core doesn't copy (getter-only members of other app classes)
        for (c in classes.filter { it.name() !in types && it.name() !in models }) {
            for (p in c.getDeclaredProperties().filter { Modifier.CONST !in it.modifiers && it.mark() != null && "${c.name()}.${it.simpleName.asString()}" !in covered }) {
                flag(c, p.simpleName.asString(), if (p.isMutable) setter(p) else getter(p), ownerKey(c) + p.simpleName.asString().replaceFirstChar(Char::uppercase))
                covered += "${c.name()}.${p.simpleName.asString()}"
            }
        }
        val constants = classes.flatMap { c -> c.getDeclaredProperties().filter { Modifier.CONST in it.modifiers && it.mark() != null }.map { c to it } }
        for ((companion, c) in constants) {
            // The constant is a static field of the class whose companion declares it
            val owner = companion.parentDeclaration as KSClassDeclaration
            val name = ownerKey(owner) + c.simpleName.asString().lowercase().replaceFirstChar(Char::uppercase)
            check(flags.add(name))
            support.addProperty(PropertySpec.builder(name, Boolean::class).addKdoc("The app has the constant `%T.%L`.", owner.toClassName(), c.simpleName.asString()).delegate("lazy { has(%S, %S) }", jvmName(owner.asStarProjectedType()), c.simpleName.asString()).build())
            covered += "${companion.name()}.${c.simpleName.asString()}"
        }
        covered += marked.filter { m -> types.keys.any { m == it || m.startsWith("$it.") } }
        val missing = marked - covered
        check(missing.isEmpty()) { "@PreviewApi declarations the generator has no rule for (ModelProcessor.kt): ${missing.sorted().joinToString()}" }
        support.addKdoc(
            "Which preview members and types (CONTRIBUTING.md, \"Preview API\") the running app has, each looked up once. An app has one when it " +
                "declares it with the stub's name and JVM signature; one it lacks must never be touched, it throws a LinkageError.\n\n" +
                "Not generated: members the app calls on the source, which sources override: %L; the types they name, used directly: %L. " +
                "Constants, inlined at compile time (each with a flag for core to map it on apps without it): %L.",
            APP_CALLED.joinToString { it.substringAfterLast("source.") }, direct.joinToString(), constants.joinToString { (o, c) -> "${o.name().substringAfterLast("model.")}.${c.simpleName.asString()}" },
        )
        support.addFunction(
            FunSpec.builder("members").addModifiers(KModifier.PRIVATE).addParameter("cls", Class::class.asClassName().parameterizedBy(STAR)).returns(SET_OF_STRING)
                .addKdoc("Methods as `name(parameter types):return type`, constructors as `<init>(parameter types)`, fields by name.")
                .addStatement("return (cls.methods.map { \"\${it.name}(\${it.parameterTypes.joinToString(\",\") { t -> t.name }}):\${it.returnType.name}\" } + cls.constructors.map { \"<init>(\${it.parameterTypes.joinToString(\",\") { t -> t.name }})\" } + cls.fields.map { it.name }).toHashSet()")
                .build(),
        )
        support.addFunction(
            FunSpec.builder("has").addModifiers(KModifier.PRIVATE).addParameter("className", String::class)
                .addParameter(ParameterSpec.builder("member", String::class.asClassName().copy(nullable = true)).defaultValue("null").build()).returns(Boolean::class)
                .addKdoc("Whether the app has the class [className], with [member] (as [members] writes it) if given; never initializes the class.")
                .addCode("return try {\n⇥Class.forName(className, false, %T::class.java.classLoader).let { member == null || member in members(it) }\n⇤} catch (_: ClassNotFoundException) {\n⇥false\n⇤} catch (_: LinkageError) {\n⇥false\n⇤}\n", APP_SUPPORT)
                .build(),
        )
        files += FileSpec.builder(APP_SUPPORT).addType(support.build()).build()
        // Aggregating: every file depends on the whole stub, so a change to it regenerates them all
        files.forEach { it.writeTo(codeGenerator, Dependencies(aggregating = true)) }
    }

    private fun withNested(c: KSClassDeclaration): Sequence<KSClassDeclaration> = sequenceOf(c) + c.declarations.filterIsInstance<KSClassDeclaration>().filter { it.classKind != ClassKind.ENUM_ENTRY }.flatMap(::withNested)

    private fun KSClassDeclaration.name() = qualifiedName!!.asString()

    private fun isPreviewApi(a: KSAnnotation) = a.annotationType.resolve().declaration.qualifiedName?.asString() == PREVIEW_API

    private fun KSAnnotated.isPreview() = annotations.any(::isPreviewApi)

    private fun KSPropertyDeclaration.mark(): KSAnnotation? = (annotations + listOfNotNull(getter, setter).flatMap { it.annotations }).firstOrNull(::isPreviewApi)

    private fun collectDirect(type: KSType) {
        (type.declaration as? KSClassDeclaration)?.name()?.takeIf { it in types }?.let { found ->
            val root = generateSequence(types.getValue(found)) { (it.parentDeclaration as? KSClassDeclaration)?.takeIf { p -> p.name() in types } }.last().name()
            types.keys.filter { it == root || it.startsWith("$root.") }.forEach { direct += it }
        }
        type.arguments.forEach { a -> a.type?.resolve()?.let(::collectDirect) }
    }

    /** Core's copy of a stub class: models and the preview types, nested as in the stub. */
    private fun coreName(decl: KSClassDeclaration): ClassName {
        val chain = generateSequence(decl) { it.parentDeclaration as? KSClassDeclaration }.toList().reversed()
        return ClassName(CORE_PACKAGES[decl.packageName.asString()] ?: error("${decl.name()}: no core package"), chain.map { it.simpleName.asString() })
    }

    private fun isCopied(name: String) = (name in types && name !in direct) || name in models

    private fun TypeName.core(): TypeName = when (this) {
        is ClassName -> if (isCopied(canonicalName)) coreName((types[canonicalName] ?: models[canonicalName])!!).copy(nullable = isNullable) else this
        is ParameterizedTypeName -> rawType.parameterizedBy(typeArguments.map { it.core() }).copy(nullable = isNullable)
        is LambdaTypeName -> LambdaTypeName.get(receiver?.core(), parameters.map { ParameterSpec.unnamed(it.type.core()) }, returnType.core()).copy(nullable = isNullable, suspending = isSuspending)
        else -> this
    }

    private fun KSType.decl() = declaration as? KSClassDeclaration

    private fun mentionsCopied(type: KSType): Boolean = type.decl()?.name()?.let(::isCopied) == true || type.arguments.any { a -> a.type?.resolve()?.let(::mentionsCopied) == true }

    private class Conversion(val code: CodeBlock, val nullable: Boolean)

    /** [expr] of [type] converted between core's copies and the app's types ([toLib]: towards the app). */
    private fun convert(expr: CodeBlock, type: KSType, toLib: Boolean): Conversion {
        if (!mentionsCopied(type)) return Conversion(expr, type.isMarkedNullable)
        val decl = type.decl()!!
        if (decl.name() == "kotlin.collections.List" && !type.isMarkedNullable) {
            val element = type.arguments.single().type!!.resolve()
            val inner = convert(CodeBlock.of("it"), element, toLib)
            return Conversion(CodeBlock.of(if (inner.nullable && !element.isMarkedNullable) "%L.mapNotNull { %L }" else "%L.map { %L }", expr, inner.code), false)
        }
        if (decl.name() == "kotlin.collections.Map" && !type.isMarkedNullable) {
            val (keyType, valueType) = type.arguments.map { it.type!!.resolve() }
            val key = convert(CodeBlock.of("entry.key"), keyType, toLib)
            val value = convert(CodeBlock.of("entry.value"), valueType, toLib)
            // An entry whose key or value the other side lacks is left out
            return if (key.nullable && !keyType.isMarkedNullable || value.nullable && !valueType.isMarkedNullable) {
                Conversion(CodeBlock.of("%L.entries.mapNotNull { entry -> %L?.let { key -> %L?.let { value -> key to value } } }.toMap()", expr, key.code, value.code), false)
            } else {
                Conversion(CodeBlock.of("%L.entries.associate { entry -> %L to %L }", expr, key.code, value.code), false)
            }
        }
        check(isCopied(decl.name())) { "converting ${decl.name()} is not supported" }
        val fn = MemberName(coreName((types[decl.name()] ?: models[decl.name()])!!).packageName, if (toLib) "toLib" else "toCore", isExtension = true)
        // An enum value or sealed case the app lacks converts to null
        val open = decl.classKind == ClassKind.ENUM_CLASS || Modifier.SEALED in decl.modifiers
        return if (type.isMarkedNullable) Conversion(CodeBlock.of("%L?.%M()", expr, fn), true) else Conversion(CodeBlock.of("%L.%M()", expr, fn), open)
    }

    // The JVM name of a parameter type, as Class.getName gives it
    private fun jvmName(type: KSType): String {
        val decl = type.decl() ?: error("${type.declaration.qualifiedName?.asString()}: a type alias or type parameter in a preview signature is not supported")
        val name = decl.name()
        PRIMITIVES[name]?.let { return if (type.isMarkedNullable) BOXED.getValue(name) else it }
        if (type.isFunctionType || type.isSuspendFunctionType) return "kotlin.jvm.functions.Function${type.arguments.size - 1 + if (type.isSuspendFunctionType) 1 else 0}"
        KOTLIN_CLASSES[name]?.let { return it }
        check(!name.startsWith("kotlin.")) { "$name: no JVM name for this Kotlin type; add it to KOTLIN_CLASSES (ModelProcessor.kt)" }
        return decl.packageName.asString() + "." + generateSequence(decl) { it.parentDeclaration as? KSClassDeclaration }.toList().reversed().joinToString("$") { it.simpleName.asString() }
    }

    // The constructor a conversion calls on the app's class: its primary one
    private fun constructorSignature(decl: KSClassDeclaration) = "<init>(${decl.primaryConstructor!!.parameters.joinToString(",") { jvmName(it.type.resolve()) }})"

    // Checks that the app has the preview classes [type] names, with the constructor the conversion calls
    private fun constructorChecks(type: KSType): List<CodeBlock> {
        val decl = type.decl() ?: return emptyList()
        // A class by the constructor called, an enum by itself: a member's JVM signature erases type arguments
        val own = when {
            decl.name() !in types -> emptyList()
            decl.classKind == ClassKind.CLASS && Modifier.SEALED !in decl.modifiers -> listOf(CodeBlock.of("has(%S, %S)", jvmName(decl.asStarProjectedType()), constructorSignature(decl)))
            decl.classKind == ClassKind.ENUM_CLASS -> listOf(CodeBlock.of("has(%S)", jvmName(decl.asStarProjectedType())))
            else -> emptyList()
        }
        return own + type.arguments.flatMap { a -> a.type?.resolve()?.let(::constructorChecks).orEmpty() }
    }

    // Method signatures as AppSupport's members() writes them: name(parameter types):return type
    private fun setter(p: KSPropertyDeclaration) = "set${p.simpleName.asString().replaceFirstChar(Char::uppercase)}(${jvmName(p.type.resolve())}):void"

    private fun getter(p: KSPropertyDeclaration) = "get${p.simpleName.asString().replaceFirstChar(Char::uppercase)}():${jvmName(p.type.resolve())}"

    private fun ownerKey(owner: KSClassDeclaration) = owner.simpleName.asString().replace(Regex("^S(?=[A-Z])"), "").replaceFirstChar(Char::lowercase)

    // A flag that the app's [owner] has the member [signature]; named by the member, or owner + member where names repeat
    private fun flag(owner: KSClassDeclaration, member: String, signature: String, flagName: String? = null, also: List<CodeBlock> = emptyList()): CodeBlock {
        val key = ownerKey(owner)
        if (owners.add(key)) {
            support.addProperty(PropertySpec.builder(key, SET_OF_STRING, KModifier.PRIVATE).delegate("lazy { members(%T::class.java) }", owner.toClassName()).build())
        }
        val name = flagName ?: if (member in repeated) key + member.replaceFirstChar(Char::uppercase) else member
        check(flags.add(name)) { "two preview members would share the flag $name" }
        support.addProperty(PropertySpec.builder(name, Boolean::class).addKdoc("`%T.%L`", owner.toClassName(), member).delegate("lazy { %L }", (listOf(CodeBlock.of("%S in %N", signature, key)) + also).joinToCode(" && ")).build())
        return CodeBlock.of("%T.%N", APP_SUPPORT, name)
    }

    // A flag that the app has [classes], each with what core uses of it: an object's INSTANCE, a class's constructor
    private fun classFlag(name: String, classes: List<KSClassDeclaration>, doc: String): CodeBlock {
        check(flags.add(name)) { "two preview types would share the flag $name" }
        val checks = classes.map { c ->
            when {
                c.classKind == ClassKind.OBJECT -> CodeBlock.of("has(%S, %S)", jvmName(c.asStarProjectedType()), "INSTANCE")
                c.classKind == ClassKind.CLASS && Modifier.SEALED !in c.modifiers -> CodeBlock.of("has(%S, %S)", jvmName(c.asStarProjectedType()), constructorSignature(c))
                else -> CodeBlock.of("has(%S)", jvmName(c.asStarProjectedType()))
            }
        }
        support.addProperty(PropertySpec.builder(name, Boolean::class).addKdoc(doc).delegate("lazy { %L }", checks.joinToCode(" && ")).build())
        return CodeBlock.of("%T.%N", APP_SUPPORT, name)
    }

    private fun defaultValue(type: KSType, mark: KSAnnotation?, what: String): CodeBlock {
        val decl = type.decl()!!
        val name = decl.name()
        val absent = mark?.arguments?.firstOrNull { it.name?.asString() == "absent" }?.value as String? ?: ""
        return when {
            type.isMarkedNullable -> CodeBlock.of("null")
            name == "kotlin.String" -> CodeBlock.of("%S", absent)
            name in setOf("kotlin.Int", "kotlin.Long", "kotlin.Short", "kotlin.Byte") -> CodeBlock.of("0")
            name == "kotlin.Boolean" -> CodeBlock.of("false")
            name == "kotlin.Float" -> CodeBlock.of("0f")
            name == "kotlin.Double" -> CodeBlock.of("0.0")
            name == "kotlin.collections.List" -> CodeBlock.of("emptyList()")
            name == "kotlin.collections.Set" -> CodeBlock.of("emptySet()")
            name == "kotlin.collections.Map" -> CodeBlock.of("emptyMap()")
            name == "kotlinx.serialization.json.JsonObject" -> CodeBlock.of("%T(emptyMap())", decl.toClassName())
            name in types && absent.isNotEmpty() -> CodeBlock.of("%T.%N", coreName(decl), absent)
            decl.classKind == ClassKind.ENUM_CLASS -> CodeBlock.of("%T.%N", decl.toClassName(), decl.declarations.filterIsInstance<KSClassDeclaration>().first { it.classKind == ClassKind.ENUM_ENTRY }.simpleName.asString())
            else -> error("$what: no default (a non-null enum or sealed preview getter names one with @PreviewApi(absent = ...))")
        }
    }

    // The model's members core's copy declares; those of its hand-written Extras base are left to the base
    private fun modelProperties(model: KSClassDeclaration): List<KSPropertyDeclaration> {
        val own = extras[model.name()]?.getAllProperties()?.map { it.simpleName.asString() }?.toSet().orEmpty()
        return model.getDeclaredProperties().filter { Modifier.CONST !in it.modifiers && it.simpleName.asString() !in own }.toList()
    }

    // Core's copy of an app model: every member, preview ones included, with the stub's nested preview types.
    private fun modelFile(model: KSClassDeclaration): FileSpec {
        val core = coreName(model)
        val type = TypeSpec.classBuilder(core).addKdoc(
            "%L as sources build it, with every member of the app's [%T] (see there for what each means). [KeiSource][keiyoushi.source.KeiSource] " +
                "hands it to the app as the app's, setting the members the app has. Generated from the stub.",
            model.simpleName.asString().removePrefix("S").replaceFirstChar(Char::lowercase).let { "A $it" }, model.toClassName(),
        ).addAnnotation(AnnotationSpec.builder(Suppress::class).addMember("%S", "PropertyName").build())
        extras[model.name()]?.let { type.superclass(it.toClassName()) }
        val ctor = model.primaryConstructor?.takeIf { model.classKind == ClassKind.CLASS }
        val ctorNames = ctor?.parameters?.map { it.name!!.asString() }.orEmpty()
        val ctorSpec = FunSpec.constructorBuilder()
        for (p in modelProperties(model)) {
            val pType = p.type.resolve()
            val name = p.simpleName.asString()
            val default = defaultValue(pType, p.mark(), "${model.name()}.$name")
            val spec = PropertySpec.builder(name, p.type.toTypeName().core()).mutable(p.isMutable)
            // A member the app deprecates stays deprecated on core's copy
            p.annotations.firstOrNull { it.shortName.asString() == "Deprecated" }?.let { deprecated ->
                spec.addAnnotation(AnnotationSpec.builder(Deprecated::class).addMember("%S", deprecated.arguments.first().value as String).build())
            }
            if (ctor != null) {
                // A class keeps its constructor, the preview members appended
                ctorSpec.addParameter(ParameterSpec.builder(name, p.type.toTypeName().core()).apply { if (name != ctorNames.firstOrNull()) defaultValue(default) }.build())
                spec.initializer(name)
            } else {
                spec.initializer(default)
            }
            type.addProperty(spec.build())
        }
        if (ctor != null) type.primaryConstructor(ctorSpec.build())
        model.declarations.filterIsInstance<KSClassDeclaration>().filter { it.isCompanionObject }.forEach { companion ->
            type.addType(
                TypeSpec.companionObjectBuilder().apply {
                    companion.getDeclaredProperties().filter { Modifier.CONST in it.modifiers }.forEach { c ->
                        addProperty(PropertySpec.builder(c.simpleName.asString(), c.type.toTypeName(), KModifier.CONST).initializer("%T.%N", model.toClassName(), c.simpleName.asString()).build())
                    }
                    if (companion.getDeclaredFunctions().any { it.simpleName.asString() == "create" }) addFunction(FunSpec.builder("create").returns(core).addStatement("return %T()", core).build())
                }.build(),
            )
        }
        nestedTypes(model).forEach { type.addType(mirror(it)) }
        return FileSpec.builder(core).addType(type.build()).build()
    }

    private fun nestedTypes(decl: KSClassDeclaration) = decl.declarations.filterIsInstance<KSClassDeclaration>().filter { it.name() in types && it.name() !in direct && !it.isCompanionObject }.toList()

    // Core's copy of a preview type and the types nested in it.
    private fun mirror(decl: KSClassDeclaration): TypeSpec {
        covered += decl.name()
        val name = coreName(decl)
        val doc = CodeBlock.of("Core's copy of [%L].", decl.name())
        val supertype = decl.superTypes.map { it.resolve().declaration }.filterIsInstance<KSClassDeclaration>().firstOrNull { it.name() in types }?.let(::coreName)
        fun TypeSpec.Builder.withNested() = apply { nestedTypes(decl).forEach { addType(mirror(it)) } }
        return when {
            decl.classKind == ClassKind.ENUM_CLASS -> TypeSpec.enumBuilder(name).addKdoc(doc).apply {
                decl.declarations.filterIsInstance<KSClassDeclaration>().filter { it.classKind == ClassKind.ENUM_ENTRY }.forEach { addEnumConstant(it.simpleName.asString()) }
            }.build()
            decl.classKind == ClassKind.OBJECT -> TypeSpec.objectBuilder(name).apply { if (Modifier.DATA in decl.modifiers) addModifiers(KModifier.DATA) }.apply { supertype?.let(::addSuperinterface) }.build()
            Modifier.SEALED in decl.modifiers -> (if (decl.classKind == ClassKind.INTERFACE) TypeSpec.interfaceBuilder(name) else TypeSpec.classBuilder(name)).addModifiers(KModifier.SEALED).addKdoc(doc)
                .apply { supertype?.let(::addSuperinterface) }.withNested().build()
            decl.classKind == ClassKind.CLASS && Modifier.OPEN !in decl.modifiers && Modifier.ABSTRACT !in decl.modifiers -> {
                val params = decl.primaryConstructor!!.parameters
                TypeSpec.classBuilder(name).addKdoc(doc).apply { if (Modifier.DATA in decl.modifiers) addModifiers(KModifier.DATA) }
                    .primaryConstructor(
                        FunSpec.constructorBuilder().addParameters(
                            params.map { p ->
                                // KSP can't read a library's default values: each one is listed in DEFAULTS
                                ParameterSpec.builder(p.name!!.asString(), p.type.toTypeName().core()).apply {
                                    val key = "${decl.name()}.${p.name!!.asString()}"
                                    when {
                                        key in DEFAULTS -> defaultValue(DEFAULTS.getValue(key))
                                        p.hasDefault -> error("$key: a default KSP can't read; add it to DEFAULTS (ModelProcessor.kt)")
                                    }
                                }.build()
                            },
                        ).build(),
                    )
                    .addProperties(params.map { PropertySpec.builder(it.name!!.asString(), it.type.toTypeName().core()).initializer(it.name!!.asString()).build() })
                    .apply { supertype?.let(::addSuperinterface) }.build()
            }
            else -> error("${decl.name()}: a preview type has to be an enum, a final class of vals, an object or a sealed type of those")
        }
    }

    // toLib/toCore of the models and of every copied preview type.
    private fun conversionsFile(): FileSpec {
        val file = FileSpec.builder("keiyoushi.source.model", "ModelConversions")
            .addAnnotation(AnnotationSpec.builder(Suppress::class).addMember("%S", "DEPRECATION").build())
        for (model in models.values) {
            val core = coreName(model)
            val lib = model.toClassName()
            val ctor = model.primaryConstructor?.takeIf { model.classKind == ClassKind.CLASS }
            val toLib = CodeBlock.builder()
            val toCore = CodeBlock.builder()
            val plain = modelProperties(model).filter { it.mark() == null && "${model.name()}.${it.simpleName.asString()}" !in BY_HAND }
            if (ctor != null) {
                val args = ctor.parameters.filter { p -> plain.any { it.simpleName.asString() == p.name?.asString() } }.map { CodeBlock.of("%N", it.name!!.asString()) }
                toLib.add("return %T(%L).also {\n", lib, args.joinToCode()).indent()
                toCore.add("return %T(%L).also {\n", core, args.joinToCode()).indent()
            } else {
                toLib.add("return %T.create().also {\n", lib).indent()
                toCore.add("return %T().also {\n", core).indent()
            }
            for (p in plain.filter { p -> ctor == null || ctor.parameters.none { it.name?.asString() == p.simpleName.asString() } }) {
                toLib.addStatement("it.%N = %N", p.simpleName.asString(), p.simpleName.asString())
                toCore.addStatement("it.%N = %N", p.simpleName.asString(), p.simpleName.asString())
            }
            for (p in modelProperties(model).filter { it.mark() != null }) {
                val name = p.simpleName.asString()
                covered += "${model.name()}.$name"
                val pType = p.type.resolve()
                val flag = flag(model, name, if (p.isMutable) setter(p) else getter(p), also = constructorChecks(pType))
                check(p.isMutable) { "${model.name()}.$name: a read-only preview member of a model is not supported" }
                for ((builder, toLibDirection) in listOf(toLib to true, toCore to false)) {
                    val c = convert(CodeBlock.of("%N", name), pType, toLibDirection)
                    if (c.nullable && !pType.isMarkedNullable) {
                        builder.addStatement("if (%L) %L?.let { value -> it.%N = value }", flag, c.code, name)
                    } else {
                        builder.addStatement("if (%L) it.%N = %L", flag, name, c.code)
                    }
                }
            }
            if (model.name() in extras || BY_HAND.any { it.startsWith(model.name() + ".") }) {
                toLib.addStatement("toLibByHand(it)")
                toCore.addStatement("toCoreByHand(it)")
            }
            toLib.unindent().add("}\n")
            toCore.unindent().add("}\n")
            file.addFunction(FunSpec.builder("toLib").addModifiers(KModifier.INTERNAL).receiver(core).returns(lib).addCode(toLib.build()).build())
            file.addFunction(FunSpec.builder("toCore").addModifiers(KModifier.INTERNAL).receiver(lib).returns(core).addCode(toCore.build()).build())
            nestedTypes(model).flatMap(::converters).forEach(file::addFunction)
        }
        // Top-level preview value types
        types.values.filter { it.parentDeclaration !is KSClassDeclaration && it.name() !in direct && it.classKind != ClassKind.OBJECT && !(it.classKind == ClassKind.INTERFACE && Modifier.SEALED !in it.modifiers) }
            .flatMap(::converters).forEach(file::addFunction)
        return file.build()
    }

    private fun caseFlag(case: KSClassDeclaration): CodeBlock {
        val name = coreName(case).simpleNames.dropWhile { it !in coreName(case).simpleNames.takeLast(2) }.joinToString("") { it.replaceFirstChar(Char::uppercase) }.replaceFirstChar(Char::lowercase)
        return if (name in flags) CodeBlock.of("%T.%N", APP_SUPPORT, name) else classFlag(name, listOf(case), "The app has `${case.name()}`.")
    }

    // toLib/toCore of a preview type and the types nested in it; enum values by name, sealed cases one by one.
    private fun converters(decl: KSClassDeclaration): List<FunSpec> {
        val core = coreName(decl)
        val lib = decl.toClassName()
        fun fn(direction: String, from: TypeName, to: TypeName, body: CodeBlock) = FunSpec.builder(direction).addModifiers(KModifier.INTERNAL).receiver(from).returns(to).addCode("return %L\n", body).build()
        val own = when {
            decl.classKind == ClassKind.ENUM_CLASS -> listOf(
                fn("toLib", core, lib.copy(nullable = true), CodeBlock.of("enumValues<%T>().firstOrNull { it.name == name }", lib)),
                fn("toCore", lib, core.copy(nullable = true), CodeBlock.of("enumValues<%T>().firstOrNull { it.name == name }", core)),
            )
            Modifier.SEALED in decl.modifiers -> {
                val cases = decl.getSealedSubclasses().toList()
                val toLib = CodeBlock.builder().add("when (this) {\n").indent()
                val toCore = CodeBlock.builder().add("when {\n").indent()
                for (c in cases) {
                    val flag = caseFlag(c)
                    if (c.classKind == ClassKind.OBJECT) {
                        toLib.add("%T -> if (%L) %T else null\n", coreName(c), flag, c.toClassName())
                        toCore.add("%L && this == %T -> %T\n", flag, c.toClassName(), coreName(c))
                    } else {
                        toLib.add("is %T -> if (%L) toLib() else null\n", coreName(c), flag)
                        toCore.add("%L && this is %T -> toCore()\n", flag, c.toClassName())
                    }
                }
                toCore.add("else -> null\n")
                listOf(
                    fn("toLib", core, lib.copy(nullable = true), toLib.unindent().add("}").build()),
                    fn("toCore", lib, core.copy(nullable = true), toCore.unindent().add("}").build()),
                ) + cases.filter { it.classKind != ClassKind.OBJECT }.flatMap(::converters)
            }
            decl.classKind == ClassKind.CLASS -> {
                val params = decl.primaryConstructor!!.parameters
                listOf(true, false).map { toLib ->
                    val args = params.map { p ->
                        val c = convert(CodeBlock.of("%N", p.name!!.asString()), p.type.resolve(), toLib)
                        check(!c.nullable || p.type.resolve().isMarkedNullable) { "${decl.name()}.${p.name!!.asString()}: a non-null enum or sealed field is not supported" }
                        c.code
                    }.joinToCode()
                    if (toLib) fn("toLib", core, lib, CodeBlock.of("%T(%L)", lib, args)) else fn("toCore", lib, core, CodeBlock.of("%T(%L)", core, args))
                }
            }
            else -> emptyList()
        }
        return own + (if (Modifier.SEALED in decl.modifiers) emptyList() else nestedTypes(decl).flatMap(::converters))
    }

    // A preview constructor of an app class core doesn't copy (SMangaUpdate): `new<Class>` falls back to the older one.
    private fun constructorFile(owner: KSClassDeclaration): FileSpec {
        val name = owner.simpleName.asString()
        val file = FileSpec.builder("keiyoushi.source.model", "New$name")
        for (c in owner.getConstructors().filter { it.isPreview() }) {
            val names = c.parameters.map { it.name!!.asString() }
            val types = c.parameters.map { jvmName(it.type.resolve()) }
            val fallback = owner.getConstructors().firstOrNull { o -> !o.isPreview() && o.parameters.map { it.name!!.asString() to jvmName(it.type.resolve()) } == names.zip(types).take(o.parameters.size) }
            covered += "${owner.name()}.<init>"
            if (fallback == null) {
                // No older constructor takes these (tachiyomix 1.7's callback constructors): only the flag; build with an older one
                flag(owner, "<init>", "<init>(${types.joinToString(",")})", ownerKey(owner) + "Callback" + c.parameters.filter { it.type.resolve().isFunctionType || it.type.resolve().isSuspendFunctionType }.joinToString("") { it.name!!.asString().replaceFirstChar(Char::uppercase) })
                continue
            }
            val extra = names.drop(fallback.parameters.size)
            val flag = flag(owner, "<init>", "<init>(${c.parameters.joinToString(",") { jvmName(it.type.resolve()) }})", ownerKey(owner) + "With" + extra.joinToString("") { it.replaceFirstChar(Char::uppercase) })
            file.addFunction(
                FunSpec.builder("new$name").addModifiers(KModifier.INTERNAL).addParameters(c.parameters.map { ParameterSpec(it.name!!.asString(), it.type.toTypeName()) }).returns(owner.toClassName())
                    .addKdoc("`%L(%L)`; on an app without it, `%L(%L)`, dropping %L.", name, names.joinToString(), name, names.take(fallback.parameters.size).joinToString(), extra.joinToString())
                    .addStatement("return if (%L) %T(%L) else %T(%L)", flag, owner.toClassName(), names.joinToString(), owner.toClassName(), names.take(fallback.parameters.size).joinToString())
                    .build(),
            )
        }
        marked.filter { it == "${owner.name()}.<init>" }.forEach { covered += it }
        return file.build()
    }

    // A preview interface sources implement: core's copy with core's types, and the bridge KSP's `$Preview` subclass implements.
    private fun interfaceFile(decl: KSClassDeclaration): FileSpec {
        covered += decl.name()
        val core = coreName(decl)
        val lib = decl.toClassName()
        val flagName = decl.simpleName.asString().replaceFirstChar(Char::lowercase)
        classFlag(flagName, types.values.filter { it == decl || it.name().startsWith(decl.name() + ".") }, "The app has [${decl.name()}] and the preview types it names: a source implementing [$core] is created as its `\$Preview` subclass.")
        val mirror = TypeSpec.interfaceBuilder(core).addKdoc(
            "Core's copy of [%T], with core's types: a source implements this one. A member whose type differs from the app's has the suffix `Core`. " +
                "On apps with [AppSupport.%N] KSP creates the source as its `\$Preview` subclass, which implements the app's interface through [%L%L]. " +
                "A concrete `@Source` class becomes `keiyoushi.source.<Class>\$Preview` there, so app features that match a source by class name " +
                "(delegated sources, enhanced trackers) don't see it on those apps.",
            lib, flagName, core.simpleName, TO_APP,
        )
        val bridge = TypeSpec.interfaceBuilder(core.simpleName + TO_APP).addSuperinterface(core).addSuperinterface(lib)
            .addKdoc("[%T] as the app's [%T]; implemented only by KSP's `\$Preview` subclasses.", core, lib)
        for (f in decl.getDeclaredFunctions()) {
            check(f.parameters.none { mentionsCopied(it.type.resolve()) }) { "${decl.name()}.${f.simpleName.asString()}: preview or model types in parameters are not supported" }
            val returns = f.returnType!!.resolve()
            val converted = mentionsCopied(returns)
            val name = f.simpleName.asString() + if (converted) "Core" else ""
            val params = f.parameters.map { ParameterSpec(it.name!!.asString(), it.type.toTypeName()) }
            val suspend = if (Modifier.SUSPEND in f.modifiers) listOf(KModifier.SUSPEND) else emptyList()
            mirror.addFunction(FunSpec.builder(name).addModifiers(suspend + KModifier.ABSTRACT).addParameters(params).returns(f.returnType!!.toTypeName().core()).build())
            if (converted) {
                val call = convert(CodeBlock.of("%N(%L)", name, params.joinToString { it.name }), returns, true)
                bridge.addFunction(
                    FunSpec.builder(f.simpleName.asString()).addModifiers(suspend + KModifier.OVERRIDE).addParameters(params).returns(f.returnType!!.toTypeName())
                        .addStatement(if (call.nullable && !returns.isMarkedNullable) "return %L ?: throw UnsupportedOperationException(%S)" else "return %L", call.code, "The app lacks this ${decl.simpleName.asString()} result")
                        .build(),
                )
            }
        }
        nestedTypes(decl).forEach { mirror.addType(mirror(it)) }
        return FileSpec.builder(core).addType(mirror.build()).addType(bridge.build()).apply { nestedTypes(decl).flatMap(::converters).forEach(::addFunction) }.build()
    }

    // A preview object the app provides (`ImageDecoder`): core's copy calls it when the app has it.
    private fun serviceFile(decl: KSClassDeclaration): FileSpec {
        covered += decl.name()
        val core = coreName(decl)
        val lib = decl.toClassName()
        val flagName = decl.simpleName.asString().replaceFirstChar(Char::lowercase)
        val service = TypeSpec.objectBuilder(core).addKdoc("Core's copy of [%T]; each function calls the app's when it has it.", lib)
        val functions = decl.getDeclaredFunctions().filter { it.isPreview() }.toList()
        val signatures = functions.map { f -> "${f.simpleName.asString()}(${f.parameters.joinToString(",") { jvmName(it.type.resolve()) }}):${f.returnType!!.resolve().let { if (it.decl()?.name() == "kotlin.Unit") "void" else jvmName(it) }}" }
        check(flags.add(flagName))
        support.addProperty(
            PropertySpec.builder(flagName, Boolean::class).addKdoc("The app has [%T] and its functions.", lib)
                .delegate("lazy { listOf(%L).all { has(%S, it) } }", (listOf("INSTANCE") + signatures).joinToString { "\"$it\"" }, lib.reflectionName())
                .build(),
        )
        for (f in functions) {
            covered += "${decl.name()}.${f.simpleName.asString()}"
            check(!mentionsCopied(f.returnType!!.resolve()) && f.parameters.none { mentionsCopied(it.type.resolve()) } && Modifier.SUSPEND !in f.modifiers) { "${decl.name()}.${f.simpleName.asString()}: preview types and suspend are not supported" }
            val params = f.parameters.map { ParameterSpec(it.name!!.asString(), it.type.toTypeName()) }
            val returns = f.returnType!!.resolve()
            val call = CodeBlock.of("%T.%N(%L)", lib, f.simpleName.asString(), params.joinToString { it.name })
            service.addFunction(
                FunSpec.builder(f.simpleName.asString()).addParameters(params).returns(f.returnType!!.toTypeName()).apply {
                    when {
                        returns.isMarkedNullable -> addKdoc("[%T.%N]; on an app without it, `null`.", lib, f.simpleName.asString()).addStatement("return if (%T.%N) %L else null", APP_SUPPORT, flagName, call)
                        else -> addKdoc("[%T.%N]; on an app without it, throws [%T].", lib, f.simpleName.asString(), IO_EXCEPTION)
                            .addStatement("if (!%T.%N) throw %T(%S)", APP_SUPPORT, flagName, IO_EXCEPTION, "The app has no ${decl.simpleName.asString()}.${f.simpleName.asString()}")
                            .addStatement("return %L", call)
                    }
                }.build(),
            )
        }
        return FileSpec.builder(core).addType(service.build()).build()
    }

    class Provider : SymbolProcessorProvider {
        override fun create(environment: SymbolProcessorEnvironment): SymbolProcessor = ModelProcessor(environment.codeGenerator, environment.options, environment.logger)
    }
}

private val IO_EXCEPTION = ClassName("java.io", "IOException")
private val SET_OF_STRING = ClassName("kotlin.collections", "Set").parameterizedBy(ClassName("kotlin", "String"))
