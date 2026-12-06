import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "C'moA"
    versionCode = 2
    contentWarning = ContentWarning.MIXED

    source {
        lang = "ja"
        baseUrl = "https://www.cmoa.jp"
    }
}

dependencies {
    implementation(project(":lib:speedbinb"))
}
