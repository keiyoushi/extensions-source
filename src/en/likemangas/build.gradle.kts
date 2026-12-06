import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "LikeMangas"
    versionCode = 1
    contentWarning = ContentWarning.MIXED
    libVersion = "1.6"

    source {
        baseUrl = "https://likemangas.org"
        lang = "en"
    }

    deeplink {
        path("/comic/..*")
    }
}

dependencies {
    implementation(libs.bundles.common)
}

// The @Source processor only applies to the main source set.
tasks.matching { it.name.startsWith("ksp") }.configureEach {
    enabled = false
}
