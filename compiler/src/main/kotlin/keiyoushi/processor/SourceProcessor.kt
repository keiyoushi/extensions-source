package keiyoushi.processor

import com.google.devtools.ksp.getAllSuperTypes
import com.google.devtools.ksp.getDeclaredFunctions
import com.google.devtools.ksp.processing.CodeGenerator
import com.google.devtools.ksp.processing.Dependencies
import com.google.devtools.ksp.processing.KSPLogger
import com.google.devtools.ksp.processing.Resolver
import com.google.devtools.ksp.processing.SymbolProcessor
import com.google.devtools.ksp.processing.SymbolProcessorEnvironment
import com.google.devtools.ksp.processing.SymbolProcessorProvider
import com.google.devtools.ksp.symbol.ClassKind
import com.google.devtools.ksp.symbol.KSAnnotated
import com.google.devtools.ksp.symbol.KSClassDeclaration
import com.google.devtools.ksp.symbol.KSDeclaration
import com.google.devtools.ksp.symbol.KSFunctionDeclaration
import com.google.devtools.ksp.symbol.KSPropertyDeclaration
import com.google.devtools.ksp.symbol.KSType
import com.google.devtools.ksp.symbol.KSTypeReference
import com.google.devtools.ksp.symbol.Modifier
import com.squareup.kotlinpoet.ClassName
import com.squareup.kotlinpoet.CodeBlock
import com.squareup.kotlinpoet.FileSpec
import com.squareup.kotlinpoet.FunSpec
import com.squareup.kotlinpoet.KModifier
import com.squareup.kotlinpoet.MemberName
import com.squareup.kotlinpoet.ParameterSpec
import com.squareup.kotlinpoet.ParameterizedTypeName.Companion.parameterizedBy
import com.squareup.kotlinpoet.PropertySpec
import com.squareup.kotlinpoet.TypeSpec
import com.squareup.kotlinpoet.asClassName
import com.squareup.kotlinpoet.buildCodeBlock
import com.squareup.kotlinpoet.joinToCode
import com.squareup.kotlinpoet.ksp.toClassName
import com.squareup.kotlinpoet.ksp.toTypeName
import com.squareup.kotlinpoet.ksp.writeTo
import java.io.File
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class PartialLocaleStrings(
    val mirrorTitle: String? = null,
    val customUrlTitle: String? = null,
    val customUrlDialogMessage: String? = null,
    val filterFetchHint: String? = null,
)

data class LocaleStrings(
    val mirrorTitle: String,
    val customUrlTitle: String,
    val customUrlDialogMessage: String,
    val filterFetchHint: String,
)

@Serializable
data class BaseUrlSpecData(
    val type: String,
    val defaultUrl: String,
    val mirrors: List<MirrorData> = emptyList(),
)

@Serializable
data class MirrorData(
    val url: String,
    val label: String = "",
)

@Serializable
data class SourceDef(
    val name: String,
    val lang: String,
    val id: Long,
    val baseUrl: BaseUrlSpecData,
)

private const val HTTP_SOURCE = "eu.kanade.tachiyomi.source.online.HttpSource"
private const val KEI_SOURCE = "keiyoushi.source.KeiSource"

// Fixed entry point FQN referenced by the generated manifest; independent of the module
// directory, the @Source class's package, and the pkgName override.
private const val GENERATED_CLASS_PACKAGE = "keiyoushi.source"
private const val GENERATED_CLASS_NAME = "Generated"

private fun KSClassDeclaration.derivesFromHttpSource(): Boolean =
    getAllSuperTypes().any { it.declaration.qualifiedName?.asString() == HTTP_SOURCE }

private val configurable = ClassName("eu.kanade.tachiyomi.source", "ConfigurableSource")
private val preferenceScreen = ClassName("androidx.preference", "PreferenceScreen")
private val mirrorPrefsClass = ClassName("keiyoushi.source", "MirrorPreferences")
private val customUrlPrefsClass = ClassName("keiyoushi.source", "CustomUrlPreferences")
private val fetchableBaseUrlClass = ClassName("keiyoushi.source", "FetchableBaseUrl")
private val getPreferencesFn = MemberName("keiyoushi.utils", "getPreferences")
private val previewSupport = ClassName("keiyoushi.preview", "PreviewSupport")
private val sourceFactoryType = ClassName("eu.kanade.tachiyomi.source", "SourceFactory")
private val sourceType = ClassName("eu.kanade.tachiyomi.source", "Source")
/** Also in gradle/build-logic/.../preview/PreviewLibrary.kt (PREVIEW_API). */
private const val PREVIEW_API = "eu.kanade.tachiyomi.annotations.PreviewApi"

/**
 * What a source needs from its app-facing subclass (CONTRIBUTING.md, "Preview API"; named `keiyoushi.source.*$Preview`,
 * which the build pass leaves alone, gradle/build-logic/.../preview/PreviewPass.kt): the app's preview [interfaces] it
 * implements, and an override for each member whose JVM descriptor names a preview type (the build pass relocates those
 * in the source itself, so only a class an app without them never loads can name the app's). The entry point creates
 * the subclass only when the app has every class in [classes].
 */
private class PreviewBridging(val interfaces: List<ClassName>, val functions: List<FunSpec>, val properties: List<PropertySpec>, val classes: Set<String>)

private fun KSAnnotated.hasPreviewApi() = annotations.any { it.annotationType.resolve().declaration.qualifiedName?.asString() == PREVIEW_API }

private fun KSClassDeclaration.isPreviewType(): Boolean = hasPreviewApi() || (parentDeclaration as? KSClassDeclaration)?.isPreviewType() == true

private fun KSType.previewDeclaration() = (declaration as? KSClassDeclaration)?.takeIf { it.isPreviewType() }

private fun KSClassDeclaration.binaryName() = packageName.asString() + "." + qualifiedName!!.asString().removePrefix(packageName.asString() + ".").replace('.', '$')

private fun KSFunctionDeclaration.root(): KSFunctionDeclaration = (findOverridee() as? KSFunctionDeclaration)?.root() ?: this

private fun KSPropertyDeclaration.root(): KSPropertyDeclaration = (findOverridee() as? KSPropertyDeclaration)?.root() ?: this

private fun KSTypeReference.isPreviewType() = resolve().previewDeclaration() != null

/** Whether a parameter or the (non-suspend) result is itself a preview type, so the JVM descriptor changes with relocation. */
private fun KSFunctionDeclaration.descriptorNamesPreviewType() = parameters.any { it.type.isPreviewType() } ||
    (Modifier.SUSPEND !in modifiers && returnType?.isPreviewType() == true)

/** A preview member of an app class (not of a preview type). */
private fun KSDeclaration.isAppPreviewMember(annotated: KSAnnotated) = annotated.hasPreviewApi() && (parentDeclaration as? KSClassDeclaration)?.isPreviewType() == false

private fun KSTypeReference.previewTypes(into: MutableSet<String>) {
    fun walk(t: KSType) {
        t.previewDeclaration()?.let { into += it.binaryName() }
        t.arguments.forEach { a -> a.type?.resolve()?.let(::walk) }
    }
    walk(resolve())
}

/** The core object with the app-facing halves of [owner]'s members (gradle/build-logic/.../preview/PreviewLibrary.kt, overridesClass). */
private fun overridesClass(owner: KSClassDeclaration) = ClassName("keiyoushi.preview.gen." + owner.packageName.asString(), owner.binaryName().substringAfterLast('.') + "Overrides")

private fun previewBridging(source: KSClassDeclaration): PreviewBridging? {
    val interfaces = source.getAllSuperTypes().mapNotNull { it.declaration as? KSClassDeclaration }
        .filter { it.classKind == ClassKind.INTERFACE && it.isPreviewType() }.toList()
    val interfaceFunctions = interfaces.flatMap { it.getDeclaredFunctions().toList() }
    // The source's overrides of preview members of app classes.
    val overridden = { root: KSDeclaration, all: Sequence<KSDeclaration> -> all.any { it != root } }
    val functions = interfaceFunctions + source.getAllFunctions().map { it.root() }.distinct()
        .filter { it.isAppPreviewMember(it) && overridden(it, source.getAllFunctions().filter { f -> f.root() == it }) }
    val bridgedFunctions = functions.filter { it.descriptorNamesPreviewType() }
    val bridgedProperties = source.getAllProperties().map { it.root() }.distinct()
        .filter { p -> (p.getter ?: p).let { p.isAppPreviewMember(it) } && p.type.isPreviewType() && overridden(p, source.getAllProperties().filter { it.root() == p }) }
        .toList()
    if (interfaces.isEmpty() && bridgedFunctions.isEmpty() && bridgedProperties.isEmpty()) return null
    val classes = interfaces.mapTo(LinkedHashSet()) { it.binaryName() }
    for (f in interfaceFunctions + bridgedFunctions) {
        f.parameters.forEach { it.type.previewTypes(classes) }
        f.returnType?.previewTypes(classes)
    }
    bridgedProperties.forEach { it.type.previewTypes(classes) }
    val functionSpecs = bridgedFunctions.map { f ->
        val name = f.simpleName.asString()
        FunSpec.builder(name).addModifiers(KModifier.OVERRIDE)
            .apply { if (Modifier.SUSPEND in f.modifiers) addModifiers(KModifier.SUSPEND) }
            .addParameters(f.parameters.map { ParameterSpec(it.name!!.asString(), it.type.toTypeName()) })
            .returns(f.returnType!!.toTypeName())
            .addStatement("return %T.%N(this, %L)", overridesClass(f.parentDeclaration as KSClassDeclaration), name, f.parameters.map { CodeBlock.of("%N", it.name!!.asString()) }.joinToCode())
            .build()
    }
    val propertySpecs = bridgedProperties.map { p ->
        val owner = overridesClass(p.parentDeclaration as KSClassDeclaration)
        val accessor = p.simpleName.asString().replaceFirstChar { it.uppercase() }
        PropertySpec.builder(p.simpleName.asString(), p.type.toTypeName(), KModifier.OVERRIDE).mutable(p.isMutable)
            .getter(FunSpec.getterBuilder().addStatement("return %T.%N(this)", owner, "get$accessor").build())
            .apply { if (p.isMutable) setter(FunSpec.setterBuilder().addParameter("value", p.type.toTypeName()).addStatement("%T.%N(this, value)", owner, "set$accessor").build()) }
            .build()
    }
    return PreviewBridging(interfaces.map { it.toClassName() }, functionSpecs, propertySpecs, classes)
}

private fun PreviewBridging.condition() = CodeBlock.of("%T.hasClasses(%L)", previewSupport, classes.map { CodeBlock.of("%S", it) }.joinToCode())

class SourceProcessor(
    private val codeGenerator: CodeGenerator,
    private val options: Map<String, String>,
    private val logger: KSPLogger,
) : SymbolProcessor {

    private val translations: Map<String, PartialLocaleStrings> by lazy {
        val path = options["kei_translations"] ?: return@lazy emptyMap()
        runCatching {
            Json.decodeFromString<Map<String, PartialLocaleStrings>>(File(path).readText())
        }.getOrElse {
            logger.warn("kei_translations: ${it.message}")
            emptyMap()
        }
    }

    private fun stringsForLang(lang: String): LocaleStrings {
        val en = translations.getValue("en")
        val locale = translations[lang] ?: translations[lang.substringBefore("-")]
        return LocaleStrings(
            mirrorTitle = locale?.mirrorTitle ?: en.mirrorTitle!!,
            customUrlTitle = locale?.customUrlTitle ?: en.customUrlTitle!!,
            customUrlDialogMessage = locale?.customUrlDialogMessage ?: en.customUrlDialogMessage!!,
            filterFetchHint = locale?.filterFetchHint ?: en.filterFetchHint!!,
        )
    }

    private var invoked = false

    override fun process(resolver: Resolver): List<KSAnnotated> {
        if (invoked) return emptyList()
        invoked = true

        val annotatedClasses = resolver
            .getSymbolsWithAnnotation("keiyoushi.annotation.Source")
            .filterIsInstance<KSClassDeclaration>()
            .toList()

        val sourcesJson = options["kei_sources"]

        if (annotatedClasses.isEmpty() && sourcesJson == null) return emptyList()

        if (annotatedClasses.isEmpty()) {
            logger.error("source {} blocks present but no @Source class found — annotate your source class with @Source")
            return emptyList()
        }

        if (annotatedClasses.size > 1) {
            val names = annotatedClasses.joinToString { it.qualifiedName?.asString() ?: it.simpleName.asString() }
            logger.error("exactly one @Source class allowed per module, found: $names", annotatedClasses.first())
            return emptyList()
        }

        val annotated = annotatedClasses.single()

        if (sourcesJson == null) {
            logger.error("@Source found but no source {} blocks in build.gradle.kts", annotated)
            return emptyList()
        }

        val sources = Json.decodeFromString<List<SourceDef>>(sourcesJson)
        if (sources.isEmpty()) {
            logger.error("@Source found but source list is empty", annotated)
            return emptyList()
        }

        val annotatedClass = annotated.toClassName()
        val superTypeNames = annotated.getAllSuperTypes()
            .mapNotNull { it.declaration.qualifiedName?.asString() }
            .toSet()
        val isConfigurable = "eu.kanade.tachiyomi.source.ConfigurableSource" in superTypeNames

        if (KEI_SOURCE !in superTypeNames) {
            logger.error("@Source class must derive from KeiSource (directly or through a theme); HttpSource is no longer supported", annotated)
            return emptyList()
        }

        // any overrides below HttpSource; findOverridee, as KSP leaves OVERRIDE out of modifiers for compiled (theme) declarations
        val overridden = annotated.getAllProperties()
            .filter { it.findOverridee() != null && Modifier.ABSTRACT !in it.modifiers }
            .filter { prop ->
                val owner = prop.parentDeclaration as? KSClassDeclaration
                owner != null && owner.qualifiedName?.asString() != HTTP_SOURCE && owner.derivesFromHttpSource()
            }
            .map { it.simpleName.asString() }
            .toSet()
            .plus(
                annotated.getAllFunctions()
                    .filter { it.simpleName.asString() == "fetchBaseUrls" && it.findOverridee() != null }
                    .map { it.simpleName.asString() },
            )

        val fileProps = mutableListOf<PropertySpec>()

        val isConcrete = Modifier.ABSTRACT !in annotated.modifiers
        val preview = previewBridging(annotated)
        if (preview != null && isConcrete && Modifier.OPEN !in annotated.modifiers) {
            logger.error("${annotated.simpleName.asString()} implements preview API the app calls; make it open so the build can generate its subclass for apps that have it", annotated)
            return emptyList()
        }
        val generatedClasses = if (sources.size == 1 && !isConcrete) {
            buildSingleSourceClasses(annotatedClass, sources.single(), isConfigurable, overridden, annotated, fileProps, preview)
        } else {
            buildSourceFactoryClasses(annotatedClass, sources, isConfigurable, overridden, annotated, fileProps, preview)
        }

        FileSpec.builder(GENERATED_CLASS_PACKAGE, GENERATED_CLASS_NAME)
            // A source's $Preview subclass shares its stock twin's preferences property.
            .apply { fileProps.distinctBy { it.name }.forEach(::addProperty) }
            .apply { generatedClasses.forEach(::addType) }
            .build()
            .writeTo(codeGenerator, Dependencies(false, annotated.containingFile!!))

        return emptyList()
    }

    private fun TypeSpec.Builder.previewMembers(preview: PreviewBridging) = apply {
        addSuperinterfaces(preview.interfaces)
        addFunctions(preview.functions)
        addProperties(preview.properties)
    }

    /**
     * One abstract source: `Generated` is the source. With preview bridging the app's loader would need it to be the
     * factory too, and it tests `is Source` first, so `Generated` becomes the factory and the source `GeneratedSource`.
     */
    private fun buildSingleSourceClasses(
        annotatedClass: ClassName,
        source: SourceDef,
        isConfigurable: Boolean,
        overridden: Set<String>,
        node: KSClassDeclaration,
        fileProps: MutableList<PropertySpec>,
        preview: PreviewBridging?,
    ): List<TypeSpec> {
        if (preview == null) return listOf(buildSingleSourceClass(annotatedClass, source, isConfigurable, overridden, node, fileProps))
        val stock = ClassName(GENERATED_CLASS_PACKAGE, "${GENERATED_CLASS_NAME}Source")
        val withPreview = ClassName(GENERATED_CLASS_PACKAGE, "${stock.simpleName}\$Preview")
        return listOf(
            factory(CodeBlock.of("return listOf(if (%L) %T() else %T())", preview.condition(), withPreview, stock)),
            TypeSpec.classBuilder(stock).addModifiers(KModifier.INTERNAL, KModifier.OPEN).superclass(annotatedClass)
                .applySourceMembers(source, "", fileProps, isConfigurable, overridden, node).build(),
            TypeSpec.classBuilder(withPreview).addModifiers(KModifier.INTERNAL).superclass(stock).previewMembers(preview).build(),
        )
    }

    private fun buildSingleSourceClass(
        annotatedClass: ClassName,
        source: SourceDef,
        isConfigurable: Boolean,
        overridden: Set<String>,
        node: KSClassDeclaration,
        fileProps: MutableList<PropertySpec>,
    ): TypeSpec = TypeSpec.classBuilder(GENERATED_CLASS_NAME)
        .addModifiers(KModifier.INTERNAL)
        .superclass(annotatedClass)
        .applySourceMembers(source, "", fileProps, isConfigurable, overridden, node)
        .build()

    private fun factory(createSources: CodeBlock) = TypeSpec.classBuilder(GENERATED_CLASS_NAME)
        .addModifiers(KModifier.INTERNAL)
        .addSuperinterface(sourceFactoryType)
        .addFunction(
            FunSpec.builder("createSources")
                .addModifiers(KModifier.OVERRIDE)
                .returns(List::class.asClassName().parameterizedBy(sourceType))
                .addCode(createSources)
                .build(),
        )
        .build()

    /**
     * Several sources, or a concrete one. With preview bridging each source is created as its `$Preview` subclass
     * when the app has the preview API; the stock-path classes stay as without it.
     */
    private fun buildSourceFactoryClasses(
        annotatedClass: ClassName,
        sources: List<SourceDef>,
        isConfigurable: Boolean,
        overridden: Set<String>,
        node: KSClassDeclaration,
        fileProps: MutableList<PropertySpec>,
        preview: PreviewBridging?,
    ): List<TypeSpec> {
        val previewClasses = mutableListOf<TypeSpec>()
        // A concrete @Source class is instantiated directly (preserving its FQN) instead of
        // being wrapped in an anonymous subclass, whose qualifiedName would be null and break
        // app-side deligated sources or enhanced trackers
        val isConcrete = Modifier.ABSTRACT !in node.modifiers
        val ctorParams = node.primaryConstructor?.parameters.orEmpty()
            .mapNotNull { it.name?.asString() }
            .toSet()

        if (isConcrete) {
            validateConcreteSource(node, sources, overridden, ctorParams)
        }

        val createSourcesCode = CodeBlock.builder()
            .add("return listOf(\n")
            .indent()
            .apply {
                for ((index, source) in sources.withIndex()) {
                    val stock = if (isConcrete) {
                        buildConcreteSource(annotatedClass, source, ctorParams)
                    } else {
                        CodeBlock.of(
                            "%L",
                            TypeSpec.anonymousClassBuilder()
                                .superclass(annotatedClass)
                                .applySourceMembers(source, index.toString(), fileProps, isConfigurable, overridden, node)
                                .build(),
                        )
                    }
                    if (preview == null) {
                        add("%L,\n", stock)
                        continue
                    }
                    val withPreview = if (isConcrete) {
                        val subclass = ClassName(GENERATED_CLASS_PACKAGE, "${annotatedClass.simpleNames.joinToString("_")}\$Preview")
                        if (index == 0) {
                            val params = node.primaryConstructor!!.parameters.filter { it.name!!.asString() in ctorParams }
                            previewClasses += TypeSpec.classBuilder(subclass).addModifiers(KModifier.PRIVATE)
                                .primaryConstructor(FunSpec.constructorBuilder().addParameters(params.map { ParameterSpec(it.name!!.asString(), it.type.toTypeName()) }).build())
                                .superclass(annotatedClass)
                                .apply { params.forEach { addSuperclassConstructorParameter("%1N = %1N", it.name!!.asString()) } }
                                .previewMembers(preview).build()
                        }
                        buildConcreteSource(subclass, source, ctorParams)
                    } else {
                        val subclass = ClassName(GENERATED_CLASS_PACKAGE, "$GENERATED_CLASS_NAME\$$index\$Preview")
                        previewClasses += TypeSpec.classBuilder(subclass).addModifiers(KModifier.PRIVATE).superclass(annotatedClass)
                            .applySourceMembers(source, index.toString(), fileProps, isConfigurable, overridden, node)
                            .previewMembers(preview).build()
                        CodeBlock.of("%T()", subclass)
                    }
                    add("if (%L) %L else %L,\n", preview.condition(), withPreview, stock)
                }
            }
            .unindent()
            .add(")")
            .build()

        return listOf(factory(createSourcesCode)) + previewClasses
    }

    private fun validateConcreteSource(
        node: KSClassDeclaration,
        sources: List<SourceDef>,
        overridden: Set<String>,
        ctorParams: Set<String>,
    ) {
        val className = node.simpleName.asString()

        if (sources.any { it.baseUrl.type != "static" }) {
            logger.error(
                "A concrete @Source class ($className) only supports a static baseUrl; " +
                    "make it abstract to use a mirror/custom baseUrl.",
                node,
            )
        }

        if ("id" !in ctorParams || "lang" !in ctorParams) {
            logger.error(
                "A concrete @Source class ($className) must declare `override val lang` and " +
                    "`override val id` as primary constructor parameters.",
                node,
            )
        }

        if ("versionId" in overridden || "versionId" in ctorParams) {
            logger.error(
                "versionId is owned by the DSL; remove `versionId` from $className " +
                    "(set 'versionId = …' in the source { } block if you need a specific value).",
                node,
            )
        }

        if ("name" !in ctorParams && "name" in overridden) {
            logger.warn("name is provided by $className; the DSL name is used for metadata only.", node)
        }
        
        if ("baseUrl" !in ctorParams && "baseUrl" in overridden) {
            logger.warn("baseUrl is provided by $className; the DSL baseUrl is used for metadata/hosts only.", node)
        }
    }

    private fun buildConcreteSource(
        sourceClass: ClassName,
        source: SourceDef,
        ctorParams: Set<String>,
    ): CodeBlock = buildCodeBlock {
        add("%T(\n", sourceClass)
        indent()
        if ("name" in ctorParams) add("name = %S,\n", source.name)
        if ("lang" in ctorParams) add("lang = %S,\n", source.lang)
        if ("id" in ctorParams) add("id = %LL,\n", source.id)
        if ("baseUrl" in ctorParams) add("baseUrl = %S,\n", source.baseUrl.defaultUrl)
        unindent()
        add(")")
    }

    private fun TypeSpec.Builder.applySourceMembers(
        source: SourceDef,
        suffix: String,
        fileProps: MutableList<PropertySpec>,
        isConfigurable: Boolean,
        overridden: Set<String>,
        node: KSClassDeclaration,
    ): TypeSpec.Builder = apply {
        val className = node.simpleName.asString()

        if ("filterFetchHint" in overridden) {
            logger.error("filterFetchHint is owned by the DSL; remove 'override val filterFetchHint' from $className (it is generated per language from core/translations)", node)
        } else {
            addProperty(
                PropertySpec.builder("filterFetchHint", String::class.asClassName(), KModifier.OVERRIDE, KModifier.PROTECTED)
                    .getter(FunSpec.getterBuilder().addStatement("return %S", stringsForLang(source.lang).filterFetchHint).build())
                    .build(),
            )
        }

        if ("name" in overridden) {
            logger.warn("name is provided by $className; skipping generated name (DSL name is used for metadata only)", node)
        } else {
            addProperty(
                PropertySpec.builder("name", String::class.asClassName(), KModifier.OVERRIDE)
                    .getter(FunSpec.getterBuilder().addStatement("return %S", source.name).build())
                    .build(),
            )
        }

        if ("lang" in overridden) {
            logger.error("lang is owned by the DSL; remove 'override val lang' from $className", node)
        } else {
            addProperty(
                PropertySpec.builder("lang", String::class.asClassName(), KModifier.OVERRIDE)
                    .getter(FunSpec.getterBuilder().addStatement("return %S", source.lang).build())
                    .build(),
            )
        }

        if ("versionId" in overridden) {
            logger.error("versionId is owned by the DSL; remove 'override val versionId' from $className (set 'versionId = …' in the source { } block)", node)
        }

        if ("id" in overridden) {
            logger.error("id is owned by the DSL; remove 'override val id' from $className (set 'id = …' in the source { } block if you need a specific value)", node)
        } else {
            addProperty(
                PropertySpec.builder("id", Long::class.asClassName(), KModifier.OVERRIDE)
                    .getter(FunSpec.getterBuilder().addStatement("return %LL", source.id).build())
                    .build(),
            )
        }

        val urlSpec = source.baseUrl
        val fetchesBaseUrl = "fetchBaseUrls" in overridden
        if (fetchesBaseUrl && urlSpec.type == "static") {
            logger.error("fetchBaseUrls is overridden in $className but needs a mirrors(...) or custom(...) baseUrl", node)
        }
        when {
            "baseUrl" in overridden && urlSpec.type == "static" ->
                logger.warn("baseUrl is provided by $className; skipping generated baseUrl (DSL baseUrl is used for metadata/hosts only)", node)
            "baseUrl" in overridden ->
                logger.error("baseUrl is overridden in $className but the DSL declares a ${urlSpec.type} baseUrl, which is generated.", node)
            urlSpec.type == "static" -> {
                addProperty(
                    PropertySpec.builder("baseUrl", String::class.asClassName(), KModifier.OVERRIDE)
                        .getter(FunSpec.getterBuilder().addStatement("return %S", urlSpec.defaultUrl).build())
                        .build(),
                )
            }
            urlSpec.type == "mirrors" -> {
                val strings = stringsForLang(source.lang)
                val prefsName = "mirrorPrefs$suffix"
                val initializer = CodeBlock.builder()
                    .add("%T(\n", mirrorPrefsClass)
                    .indent()
                    .add("preferences = %M(%LL),\n", getPreferencesFn, source.id)
                    .add("defaultMirrors = arrayOf(\n")
                    .indent()
                    .apply {
                        urlSpec.mirrors.forEach { mirror ->
                            add("%S to %S,\n", mirror.label, mirror.url)
                        }
                    }
                    .unindent()
                    .add("),\n")
                    .add("title = %S,\n", strings.mirrorTitle)
                    .unindent()
                    .add(")")
                    .build()
                fileProps += PropertySpec.builder(prefsName, mirrorPrefsClass)
                    .addModifiers(KModifier.PRIVATE)
                    .initializer(initializer)
                    .build()
                addProperty(
                    PropertySpec.builder("baseUrl", String::class.asClassName(), KModifier.OVERRIDE)
                        .getter(FunSpec.getterBuilder().addStatement("return %N.baseUrl", prefsName).build())
                        .build(),
                )
                if (fetchesBaseUrl) addFetchableBaseUrl(prefsName)
                addPreferenceScreen(isConfigurable) { addStatement("%N.setupPreferenceScreen(screen)", prefsName) }
                if (!isConfigurable) addSuperinterface(configurable)
            }
            urlSpec.type == "custom" -> {
                val strings = stringsForLang(source.lang)
                val prefsName = "customUrlPrefs$suffix"
                val initializer = CodeBlock.builder()
                    .add("%T(\n", customUrlPrefsClass)
                    .indent()
                    .add("preferences = %M(%LL),\n", getPreferencesFn, source.id)
                    .add("hardcodedUrl = %S,\n", urlSpec.defaultUrl)
                    .add("title = %S,\n", strings.customUrlTitle)
                    .add("dialogMessage = %S,\n", strings.customUrlDialogMessage)
                    .unindent()
                    .add(")")
                    .build()
                fileProps += PropertySpec.builder(prefsName, customUrlPrefsClass)
                    .addModifiers(KModifier.PRIVATE)
                    .initializer(initializer)
                    .build()
                addProperty(
                    PropertySpec.builder("baseUrl", String::class.asClassName(), KModifier.OVERRIDE)
                        .getter(FunSpec.getterBuilder().addStatement("return %N.baseUrl", prefsName).build())
                        .build(),
                )
                if (fetchesBaseUrl) addFetchableBaseUrl(prefsName)
                addPreferenceScreen(isConfigurable) { addStatement("%N.setupPreferenceScreen(screen)", prefsName) }
                if (!isConfigurable) addSuperinterface(configurable)
            }
        }
    }

    private fun TypeSpec.Builder.addFetchableBaseUrl(prefsName: String) {
        addProperty(
            PropertySpec.builder("fetchableBaseUrl", fetchableBaseUrlClass, KModifier.OVERRIDE, KModifier.PROTECTED)
                .getter(FunSpec.getterBuilder().addStatement("return %N", prefsName).build())
                .build(),
        )
    }

    private fun TypeSpec.Builder.addPreferenceScreen(
        callSuper: Boolean,
        addPrefs: FunSpec.Builder.() -> Unit,
    ) {
        addFunction(
            FunSpec.builder("setupPreferenceScreen")
                .addModifiers(KModifier.OVERRIDE)
                .addParameter("screen", preferenceScreen)
                .apply(addPrefs)
                .apply { if (callSuper) addStatement("super.setupPreferenceScreen(screen)") }
                .build(),
        )
    }

    class Provider : SymbolProcessorProvider {
        override fun create(environment: SymbolProcessorEnvironment): SymbolProcessor =
            SourceProcessor(environment.codeGenerator, environment.options, environment.logger)
    }
}
