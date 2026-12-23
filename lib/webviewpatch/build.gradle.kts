plugins {
    alias(kei.plugins.library)
}

// The public API (webViewPatches) only. The patches themselves live in the Keiyoushi Runtime, reached through this
// module's generated RuntimeModules.webviewpatch.
keiyoushiRuntime {
    requires("webviewpatch", api = 2)
}

dependencies {
    implementation(libs.keiyoushi.runtime.api.webviewpatch)
}
