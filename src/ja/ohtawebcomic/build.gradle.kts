import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Ohta Web Comic"
    versionCode = 1
    contentWarning = ContentWarning.MIXED

    source {
        lang = "ja"
        baseUrl = "https://webcomic.ohtabooks.com"
    }
}

dependencies {
    implementation(project(":lib:speedbinb"))
}
