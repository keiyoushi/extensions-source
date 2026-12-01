package io.github.keiyoushi.gradle.internal

// To support a new libVersion, add it here and map it to its stub module in extensionsLib()
internal val VALID_LIB_VERSIONS = listOf("1.6")

internal fun extensionsLib(libVersion: String) = when (libVersion) {
    "1.6" -> ":stub"
    else -> error("libVersion $libVersion is not supported. Supported versions: $VALID_LIB_VERSIONS")
}
