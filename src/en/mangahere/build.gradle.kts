import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Mangahere"
    versionCode = 5
    contentWarning = ContentWarning.MIXED

    source {
        lang = "en"
        baseUrl = "https://www.mangahere.cc"
        id = 2L
    }

    deeplink {
        host("www.mangahere.cc")
        host("m.mangahere.cc")
        path("/manga/..*")
    }
}

dependencies {
    implementation(project(":lib:unpacker"))
}
