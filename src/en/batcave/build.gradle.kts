import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "BatCave"
    versionCode = 18
    contentWarning = ContentWarning.MIXED

    source {
        lang = "en"
        baseUrl = "https://batcave.biz"
    }

    deeplink {
        path("/..*-..*\\.html")
    }
}

dependencies {
    implementation(project(":lib:cronet"))
}
