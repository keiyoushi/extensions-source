import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Comic Festa"
    versionCode = 5
    contentWarning = ContentWarning.MIXED

    source {
        lang = "ja"
        baseUrl = "https://comic.iowl.jp"
    }
}

dependencies {
    implementation(project(":lib:clipstudioreader"))
}
