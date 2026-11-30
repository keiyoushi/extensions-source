package io.github.keiyoushi.gradle.preview

import io.github.keiyoushi.gradle.tasks.readEntries
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.objectweb.asm.ClassReader
import org.objectweb.asm.commons.ClassRemapper
import org.objectweb.asm.commons.Remapper
import org.objectweb.asm.tree.ClassNode
import org.objectweb.asm.tree.MethodInsnNode
import java.io.File
import java.net.URLClassLoader
import java.nio.file.Files

/**
 * Bytecode in, rewritten bytecode out, then loaded against a stock app (no preview members) and a preview app (all of
 * them). Fixtures: the preview* source sets in build.gradle.kts; core's generated half comes from [CoreGenerator].
 */
class PreviewPassTest {
    private fun dirs(key: String) = System.getProperty(key)!!.split(File.pathSeparator).map(::File).filter { it.exists() }

    private fun classes(key: String): Map<String, ByteArray> = dirs(key).flatMap { root ->
        root.walkTopDown().filter { it.isFile && it.name.endsWith(".class") }
            .map { it.relativeTo(root).invariantSeparatorsPath.removeSuffix(".class") to it.readBytes() }
            .toList()
    }.toMap()

    private val stdlib = File(KotlinVersion::class.java.protectionDomain.codeSource.location.toURI())

    private fun pass(input: Map<String, ByteArray>): Map<String, ByteArray> = ClassPath(dirs("previewStub") + stdlib).use { PreviewPass(it).run(input) }

    private fun extension(key: String) = pass(classes(key) + classes("previewCore"))

    private fun app(key: String): ClassLoader = URLClassLoader((dirs(key) + stdlib).map { it.toURI().toURL() }.toTypedArray(), ClassLoader.getPlatformClassLoader())

    private class ExtensionLoader(private val classes: Map<String, ByteArray>, parent: ClassLoader) : ClassLoader(parent) {
        override fun findClass(name: String): Class<*> {
            val bytes = classes[name.replace('.', '/')] ?: throw ClassNotFoundException(name)
            return defineClass(name, bytes, 0, bytes.size)
        }
    }

    private fun sources(output: Map<String, ByteArray>, app: ClassLoader): List<Any> {
        val loader = ExtensionLoader(output, app)
        val entry = loader.loadClass("keiyoushi.source.Generated").getConstructor().newInstance()
        assertTrue(app.loadClass("eu.kanade.tachiyomi.source.SourceFactory").isInstance(entry))
        @Suppress("UNCHECKED_CAST")
        return entry.javaClass.getMethod("createSources").invoke(entry) as List<Any>
    }

    private fun exercise(source: Any): Map<String, String> {
        @Suppress("UNCHECKED_CAST")
        val result = source.javaClass.getMethod("exercise").invoke(source) as Map<String, Any?>
        return result.mapValues { it.value.toString() }
    }

    private val appPreviewTypes = setOf(
        "eu/kanade/tachiyomi/source/model/SManga\$Rating",
        "eu/kanade/tachiyomi/source/model/SManga\$ContentRating",
        "eu/kanade/tachiyomi/source/ResolvableSource",
        "eu/kanade/tachiyomi/source/ResolvableSource\$Resource",
        "eu/kanade/tachiyomi/source/MetaListener",
        "eu/kanade/tachiyomi/Decoder",
    )

    private fun names(bytes: ByteArray): Set<String> {
        val seen = HashSet<String>()
        ClassReader(bytes).accept(
            ClassRemapper(
                ClassNode(),
                object : Remapper() {
                    override fun map(internalName: String): String = internalName.also { seen += it }
                },
            ),
            0,
        )
        return seen
    }

    @Test
    fun `rewrites call sites and relocates preview types`() {
        val out = extension("previewExt")
        for (t in appPreviewTypes - "eu/kanade/tachiyomi/Decoder") assertNotNull("relocated $t", out[relocated(t)])
        assertNotNull(out[shimsClass("eu/kanade/tachiyomi/source/model/SManga")])

        // Classes every app loads name no app type an older app lacks; only core's shims, converters, adapters and
        // overrides, and the $Preview subclasses, do.
        val appFacing = Regex("(Shims|Overrides(\\$.*)?|ToApp|FromApp|ConversionsKt)$")
        for ((name, bytes) in out) {
            if ("\$Preview" in name || (name.startsWith(GEN) && appFacing.containsMatchIn(name))) continue
            assertTrue("$name names ${names(bytes).intersect(appPreviewTypes)}", names(bytes).intersect(appPreviewTypes).isEmpty())
        }

        val node = ClassNode().also { ClassReader(out.getValue("ext/TestSource")).accept(it, 0) }
        val calls = node.methods.first { it.name == "exercise" }.instructions.filterIsInstance<MethodInsnNode>()
        assertTrue(calls.any { it.owner == shimsClass("eu/kanade/tachiyomi/source/model/SManga") && it.name == "setAltTitles" && it.desc == "(Leu/kanade/tachiyomi/source/model/SManga;Ljava/util/List;)V" })
        assertTrue(calls.none { it.owner == "eu/kanade/tachiyomi/source/model/SManga" && it.name == "setAltTitles" })
        assertTrue(node.interfaces.contains(relocated("eu/kanade/tachiyomi/source/ResolvableSource")))
        // The extension's implementations of converted members are preview$m; fetch keeps an app-facing twin in place.
        assertTrue(node.methods.any { it.name == "preview\$resolve" } && node.methods.none { it.name == "resolve" })
        assertTrue(node.methods.any { it.name == "preview\$fetch" } && node.methods.any { it.name == "fetch" })
        assertTrue(node.interfaces.contains(markerClass("eu/kanade/tachiyomi/source/online/HttpSource", "pageRating")))
        // The service field is typed Object: old apps lack the class.
        assertEquals("Ljava/lang/Object;", node.fields.first { it.name == "decoder" }.desc)
    }

    private val common = mapOf("version" to "7", "selfResolve" to "5", "viaInterface" to "5", "selfFetch" to "Nothing", "viaBase" to "10", "coverViaBase" to "4")

    @Test
    fun `stock app gets the absent values`() {
        val sources = sources(extension("previewExt"), app("previewStock"))
        assertEquals(listOf("ext.TestSource", "ext.PlainSource"), sources.map { it.javaClass.name })
        // Reflection over the source works: no member names a class the app lacks.
        sources[0].javaClass.declaredFields
        sources[0].javaClass.methods
        val expected = common + mapOf(
            "altTitles" to "[]",
            "contentRating" to "SAFE",
            "rating" to "null",
            "links" to "[]",
            "language" to "",
            "locked" to "false",
            "tags" to "[]",
            "accessDefault" to "Open",
            "access" to "Open",
            "present" to "false/false",
            "label" to "null",
            "metaVersion" to "0",
            "appListener" to "null",
            "decode" to "IOException",
            "related" to "null",
            "thumb" to "null",
            "hint" to "ext+null",
            "hintViaBase" to "ext+null",
            "ref" to "[]",
        )
        assertEquals(expected, exercise(sources[0]))
    }

    @Test
    fun `preview app gets the members, converted both ways`() {
        val app = app("previewStub")
        val sources = sources(extension("previewExt"), app)
        val source = sources[0]
        assertEquals("keiyoushi.source.TestSource\$Preview", source.javaClass.name)
        assertEquals("ext.PlainSource", sources[1].javaClass.name)
        val resolvable = app.loadClass("eu.kanade.tachiyomi.source.ResolvableSource")
        assertTrue(resolvable.isInstance(source))
        assertEquals(42L, app.loadClass("eu.kanade.tachiyomi.source.Source").getMethod("getId").invoke(source))

        val expected = common + mapOf(
            "altTitles" to "[a, b]",
            "contentRating" to "ADULT",
            "rating" to "9.3/10/5",
            "links" to "[site:[SUGGESTIVE]]",
            "language" to "app",
            "locked" to "true",
            "tags" to "[rating]",
            "accessDefault" to "Open",
            "access" to "Scheduled(unlockAt=1970-01-01T00:00:05Z)",
            "present" to "true/true",
            "label" to "preview-app",
            "metaVersion" to "3",
            "appListener" to "app saw 1.0 and 1",
            "decode" to "decoded img",
            "related" to "1",
            "thumb" to "app-thumb@2.0",
            "hint" to "ext+app-hint",
            "hintViaBase" to "ext+app-hint",
            "ref" to "[ref]",
        )
        assertEquals(expected, exercise(source))

        // The app calls the extension's override with its own types.
        val rating = app.loadClass("eu.kanade.tachiyomi.source.online.HttpSource").getMethod("pageRating", Int::class.java).invoke(source, 3)
        assertSame(app, rating.javaClass.classLoader)
        assertEquals("Rating(value=3.0, max=10, votes=1)", rating.toString())

        val cover = app.loadClass("eu.kanade.tachiyomi.source.online.HttpSource").getMethod("getCover").invoke(source)
        assertEquals("Rating(value=1.0, max=4, votes=null)", cover.toString())

        // The app resolves through its own interface; sealed values come back as the app's classes, nested cases too.
        val resolve = resolvable.getMethod("resolve", String::class.java)
        val manga = resolve.invoke(source, "xm")
        assertEquals("eu.kanade.tachiyomi.source.ResolvableSource\$Resource\$Manga", manga.javaClass.name)
        assertSame(app, manga.javaClass.classLoader)
        val sManga = manga.javaClass.getMethod("getManga").invoke(manga)
        assertEquals("resolved", sManga.javaClass.getMethod("getTitle").invoke(sManga))
        assertEquals("Rating(value=4.5, max=5, votes=null)", manga.javaClass.getMethod("getRating").invoke(manga).toString())
        val nothing = app.loadClass("eu.kanade.tachiyomi.source.ResolvableSource\$Resource\$Nothing").getField("INSTANCE").get(null)
        assertSame(nothing, resolve.invoke(source, "xn"))
        val page = resolve.invoke(source, "xl")
        assertEquals("eu.kanade.tachiyomi.source.ResolvableSource\$Resource\$Listing\$Page", page.javaClass.name)
        assertEquals("Page(number=3)", page.toString())
        assertEquals(null, resolve.invoke(source, "other"))
        assertEquals(true, resolvable.getMethod("canResolve", String::class.java).invoke(source, "x1"))

        // suspend: the result crosses through the return value or, once suspended, through the continuation.
        val continuationClass = app.loadClass("kotlin.coroutines.Continuation")
        val emptyContext = app.loadClass("kotlin.coroutines.EmptyCoroutineContext").getField("INSTANCE").get(null)
        var resumed: Any? = null
        val continuation = java.lang.reflect.Proxy.newProxyInstance(app, arrayOf(continuationClass)) { _, method, args ->
            when (method.name) {
                "getContext" -> emptyContext
                "resumeWith" -> {
                    resumed = args[0]
                    Unit
                }
                else -> throw UnsupportedOperationException(method.name)
            }
        }
        val fetch = resolvable.getMethod("fetch", String::class.java, continuationClass)
        assertSame(nothing, fetch.invoke(source, "now", continuation))
        assertEquals("COROUTINE_SUSPENDED", fetch.invoke(source, "later", continuation).toString())
        source.javaClass.getMethod("completePending").invoke(source)
        assertEquals("eu.kanade.tachiyomi.source.ResolvableSource\$Resource\$Manga", resumed!!.javaClass.name)
        assertSame(app, resumed!!.javaClass.classLoader)

        // The listener the extension registered reaches the app as the app's interface.
        val listener = source.javaClass.getMethod("getListener").invoke(source)
        val metaListener = app.loadClass("eu.kanade.tachiyomi.source.MetaListener")
        assertTrue(metaListener.isInstance(listener))
        val ratingClass = app.loadClass("eu.kanade.tachiyomi.source.model.SManga\$Rating")
        val appRating = ratingClass.getConstructor(Double::class.java, Int::class.java, Integer::class.java).newInstance(1.0, 10, null)
        assertEquals("ext saw 10 and 2", metaListener.getMethod("onMeta", ratingClass, List::class.java).invoke(listener, appRating, listOf(appRating, appRating)))
    }

    @Test
    fun `single-source entry point - stock path keeps the source class`() {
        val out = extension("previewExtSingle")
        val stock = sources(out, app("previewStock")).single()
        assertEquals("keiyoushi.source.GeneratedSource", stock.javaClass.name)
        val app = app("previewStub")
        val preview = sources(out, app).single()
        assertEquals("keiyoushi.source.GeneratedSource\$Preview", preview.javaClass.name)
        assertTrue(app.loadClass("eu.kanade.tachiyomi.source.ResolvableSource").isInstance(preview))
        assertEquals(99L, preview.javaClass.getMethod("getId").invoke(preview))
        // $Preview classes are KSP's, written against the app's types; the pass leaves them alone.
        val input = classes("previewExtSingle")
        assertArrayEquals(input.getValue("keiyoushi/source/GeneratedSource\$Preview"), out.getValue("keiyoushi/source/GeneratedSource\$Preview"))
    }

    @Test
    fun `no preview interface - no subclass, untouched classes byte for byte`() {
        val input = classes("previewExtPlain") + classes("previewCore")
        val out = pass(input)
        assertArrayEquals(input.getValue("keiyoushi/source/Generated"), out.getValue("keiyoushi/source/Generated"))
        assertArrayEquals(input.getValue("plain/UntouchedSource"), out.getValue("plain/UntouchedSource"))

        val stock = sources(out, app("previewStock"))
        assertEquals(listOf("plain.ShimSource", "plain.UntouchedSource"), stock.map { it.javaClass.name })
        assertEquals("[]/2/2", stock[0].javaClass.getMethod("exercise").invoke(stock[0]))

        val app = app("previewStub")
        val preview = sources(out, app)
        assertEquals(listOf("plain.ShimSource", "plain.UntouchedSource"), preview.map { it.javaClass.name })
        assertEquals("[x]/2/2", preview[0].javaClass.getMethod("exercise").invoke(preview[0]))
        // The same-descriptor override reaches the app converted, without a subclass.
        val ratings = app.loadClass("eu.kanade.tachiyomi.source.online.HttpSource").getMethod("ratings").invoke(preview[0]) as List<*>
        assertSame(app, ratings.single()!!.javaClass.classLoader)
        assertEquals("Rating(value=1.0, max=2, votes=null)", ratings.single().toString())

        // Single-source entry point: stays the source class itself on every app.
        val single = pass(classes("previewExtSinglePlain") + classes("previewCore"))
        for (appLoader in listOf(app("previewStock"), app("previewStub"))) {
            val source = ExtensionLoader(single, appLoader).loadClass("keiyoushi.source.Generated").getDeclaredConstructor().also { it.isAccessible = true }.newInstance()
            assertTrue(appLoader.loadClass("eu.kanade.tachiyomi.source.Source").isInstance(source))
            assertFalse(appLoader.loadClass("eu.kanade.tachiyomi.source.SourceFactory").isInstance(source))
        }
    }

    @Test
    fun `classes without preview use pass through untouched`() {
        val input = classes("previewExt").filterKeys { it == "ext/PlainSource" } + classes("previewCore")
        assertSame(input, pass(input))
    }

    @Test
    fun `uses without an absent value fail the build`() {
        val bad = classes("previewBad")
        fun failure(cls: String) = assertThrows(PreviewApiException::class.java) { pass(mapOf(cls to bad.getValue(cls))) }.message!!
        assertTrue(failure("bad/UsesRequired"), failure("bad/UsesRequired").contains("returns a non-null"))
        assertTrue(failure("bad/UsesAccess"), failure("bad/UsesAccess").contains("must name one of its object cases [Locked, Open]"))
        assertTrue(failure("bad/UsesMode"), failure("bad/UsesMode").contains("must name one of [SAFE, SUGGESTIVE, ADULT]"))
        assertTrue(failure("bad/SuperRatings"), failure("bad/SuperRatings").contains("calls super.ratings"))
        assertTrue(failure("bad/OwnRating"), failure("bad/OwnRating").contains("no generated \$Preview subclass"))
    }

    @Test
    fun `lib declarations the build can't copy fail core's generation`() {
        val message = assertThrows(PreviewApiException::class.java) {
            ClassPath(dirs("previewStub") + dirs("previewBadLib") + stdlib).use { CoreGenerator(PreviewLibrary(Hierarchy(it))).generate() }
        }.message!!
        assertTrue(message, message.contains("mutable property x"))
        assertTrue(message, message.contains("extends the app class eu.kanade.tachiyomi.bad.Filter"))
        assertTrue(message, message.contains("throwing \"Stub!\""))
        assertTrue(message, message.contains("declares functions (twice)"))
    }

    @Test
    fun `a class in two inputs fails the build`() {
        val a = Files.createTempDirectory("a").toFile()
        val b = Files.createTempDirectory("b").toFile()
        for (root in listOf(a, b)) File(root, "x/Y.class").apply { parentFile.mkdirs() }.writeBytes(byteArrayOf(1))
        val message = assertThrows(PreviewApiException::class.java) { readEntries(listOf(a, b), emptyList()) }.message!!
        assertTrue(message, message.contains("duplicate class x/Y.class"))
    }

    @Test
    fun `a signed dependency jar's manifest and signature are dropped`() {
        val jar = Files.createTempFile("signed", ".jar").toFile()
        java.util.jar.JarOutputStream(jar.outputStream()).use { out ->
            for (name in listOf("META-INF/MANIFEST.MF", "META-INF/SIGNER.SF", "META-INF/SIGNER.RSA", "META-INF/SIGNER.EC", "META-INF/services/x.Y", "x/Y.class", "x/res.txt")) {
                out.putNextEntry(java.util.zip.ZipEntry(name))
                out.write(byteArrayOf(1))
                out.closeEntry()
            }
        }
        val entries = readEntries(emptyList(), listOf(jar))
        assertEquals(setOf("x/Y"), entries.classes.keys)
        assertEquals(setOf("META-INF/services/x.Y", "x/res.txt"), entries.resources.keys)
    }
}
