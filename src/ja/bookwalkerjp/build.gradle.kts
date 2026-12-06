import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "BookWalker Japan"
    versionCode = 7
    contentWarning = ContentWarning.MIXED

    source {
        lang = "ja"
        baseUrl = "https://bookwalker.jp"
    }
}

dependencies {
    implementation(project(":lib:publus"))
}
