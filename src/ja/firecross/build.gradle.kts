import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "FireCross"
    versionCode = 3
    contentWarning = ContentWarning.SAFE

    source {
        lang = "ja"
        baseUrl = "https://firecross.jp"
    }
}

dependencies {
    implementation(project(":lib:clipstudioreader"))
}
