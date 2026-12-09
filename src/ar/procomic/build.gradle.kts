import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "ProComic"
    versionCode = 13
    contentWarning = ContentWarning.MIXED

    source {
        baseUrl = "https://procomic.pro"
        lang = "ar"
        versionId = 2
    }

    deeplink {
        host("procomic.pro")
        host("procomic.net")
        path("/..*-..*")
    }
}

dependencies {
    implementation(project(":lib:cronet"))
    implementation(project(":lib:imagedecoder"))
}
