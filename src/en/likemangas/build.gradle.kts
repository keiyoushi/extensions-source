import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "LikeMangas"
    versionCode = 1
    contentWarning = ContentWarning.MIXED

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
