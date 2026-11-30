package io.github.keiyoushi.gradle.tasks

import io.github.keiyoushi.gradle.preview.ClassPath
import io.github.keiyoushi.gradle.preview.PreviewApiException
import io.github.keiyoushi.gradle.preview.PreviewPass
import org.gradle.api.DefaultTask
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.Directory
import org.gradle.api.file.RegularFile
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Classpath
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.TaskAction
import java.io.File
import java.util.jar.JarFile
import java.util.jar.JarOutputStream

/**
 * Runs the preview API pass ([PreviewPass]) over every class of the variant (extension, core, theme, libs):
 * registered as the transform of `ScopedArtifact.CLASSES` for scope ALL, so R8 (APK) and
 * [CreateExtensionJarTask] (jar) both read its output.
 */
@CacheableTask
abstract class PreviewApiTask : DefaultTask() {
    @get:Classpath
    abstract val jars: ListProperty<RegularFile>

    @get:Classpath
    abstract val dirs: ListProperty<Directory>

    /** compileOnly jars (extensions-lib's, where `@PreviewApi` is read) and android.jar. */
    @get:Classpath
    abstract val libraryClasspath: ConfigurableFileCollection

    @get:OutputFile
    abstract val outputJar: RegularFileProperty

    @TaskAction
    fun transform() {
        val entries = readEntries(dirs.get().map { it.asFile }, jars.get().map { it.asFile })
        ClassPath(libraryClasspath.files.filter { it.exists() }).use { library ->
            val pass = PreviewPass(library)
            val output = pass.run(entries.classes)
            // The module's own uses, so an unintended one stands out, e.g. a DTO's `genres` read inside SManga.apply { }
            // now binding to SManga.genres. Its dependencies' (core, theme) are the same in every module.
            val own = pass.used(entries.own)
            if (own.isNotEmpty()) logger.lifecycle("$path: preview API: uses ${own.joinToString()}")
            val dependencies = pass.used(entries.classes.keys - entries.own)
            if (dependencies.isNotEmpty()) logger.info("$path: preview API: via dependencies ${dependencies.joinToString()}")
            write(output.mapKeys { "${it.key}.class" } + entries.resources)
        }
    }

    private fun write(entries: Map<String, ByteArray>) {
        val out = outputJar.get().asFile
        out.parentFile.mkdirs()
        JarOutputStream(out.outputStream().buffered()).use { jar ->
            for ((name, bytes) in entries) {
                jar.putNextEntry(fixedTimeEntry(name))
                jar.write(bytes)
                jar.closeEntry()
            }
        }
    }
}

/**
 * A dependency jar's manifest and signature: they describe that jar, not the merged output (whose classes the pass may
 * change), and ProGuard rejects a signature that no longer matches. R8 and the APK don't keep them either.
 */
private val JAR_SIGNING = Regex("META-INF/(MANIFEST\\.MF|[^/]+\\.(SF|RSA|DSA|EC)|SIG-[^/]+)", RegexOption.IGNORE_CASE)

/** Classes (by internal name) and other files of the variant; [own] are the module's classes (its class directories). */
internal class Entries(val classes: Map<String, ByteArray>, val resources: Map<String, ByteArray>, val own: Set<String>)

/** The classes and other files of [dirs] and [jars]; a class in two places fails, as it would in R8. */
internal fun readEntries(dirs: List<File>, jars: List<File>): Entries {
    val classes = sortedMapOf<String, ByteArray>()
    val resources = sortedMapOf<String, ByteArray>()
    fun add(name: String, bytes: ByteArray) {
        if (JAR_SIGNING.matches(name)) return
        if (!name.endsWith(".class") || name.startsWith("META-INF/")) {
            resources.putIfAbsent(name, bytes)
        } else if (classes.put(name.removeSuffix(".class"), bytes) != null) {
            throw PreviewApiException("Preview API: duplicate class $name")
        }
    }
    for (root in dirs) {
        root.walkTopDown().filter { it.isFile }.forEach { add(it.relativeTo(root).invariantSeparatorsPath, it.readBytes()) }
    }
    val own = classes.keys.toSet()
    for (jar in jars) {
        JarFile(jar).use { file ->
            file.entries().asSequence().filter { !it.isDirectory }.forEach { e -> add(e.name, file.getInputStream(e).use { it.readBytes() }) }
        }
    }
    return Entries(classes, resources, own)
}
