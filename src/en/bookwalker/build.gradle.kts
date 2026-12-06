import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "BookWalker"
    versionCode = 3
    contentWarning = ContentWarning.MIXED
    libVersion = "1.6"

    source {
        lang = "en"
        baseUrl = "https://bookwalker.com"
        id = 2744810059574599668L
    }

    deeplink {
        path("/series/..*")
    }
}

dependencies {
    implementation(project(":lib:e4p"))
}
