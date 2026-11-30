package io.github.keiyoushi.gradle.tasks

import io.github.keiyoushi.gradle.preview.ClassPath
import io.github.keiyoushi.gradle.preview.CoreGenerator
import io.github.keiyoushi.gradle.preview.Hierarchy
import io.github.keiyoushi.gradle.preview.PreviewLibrary
import org.gradle.api.DefaultTask
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Classpath
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.TaskAction

/** Generates core's preview API sources ([CoreGenerator]) from the `@PreviewApi` declarations on [libraryClasspath]. */
@CacheableTask
abstract class GeneratePreviewApiTask : DefaultTask() {
    /** The compile classpath: extensions-lib and what its signatures name. Full content, since default values are read from bytecode. */
    @get:Classpath
    abstract val libraryClasspath: ConfigurableFileCollection

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun generate() {
        val root = outputDir.get().asFile
        root.deleteRecursively()
        ClassPath(libraryClasspath.files.filter { it.exists() }).use { classes ->
            CoreGenerator(PreviewLibrary(Hierarchy(classes))).generate().forEach { it.writeTo(root) }
        }
    }
}
