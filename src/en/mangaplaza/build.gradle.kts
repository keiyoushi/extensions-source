import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "MangaPlaza"
    versionCode = 2
    contentWarning = ContentWarning.MIXED

    source {
        lang = "en"
        baseUrl = "https://mangaplaza.com"
    }
}

dependencies {
    implementation(project(":lib:speedbinb"))
}
