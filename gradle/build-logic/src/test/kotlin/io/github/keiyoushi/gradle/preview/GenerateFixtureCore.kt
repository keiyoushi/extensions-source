package io.github.keiyoushi.gradle.preview

import java.io.File

/** Generates the fixture core's preview sources from the fixture lib, as core's build does: `<output dir> <lib dirs>...`. */
fun main(args: Array<String>) {
    ClassPath(args.drop(1).map(::File)).use { lib ->
        val out = File(args[0]).apply { deleteRecursively() }
        CoreGenerator(PreviewLibrary(Hierarchy(lib))).generate().forEach { it.writeTo(out) }
    }
}
