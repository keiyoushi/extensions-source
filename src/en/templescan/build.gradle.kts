import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Temple Scan"
    versionCode = 73
    contentWarning = ContentWarning.NSFW

    source {
        lang = "en"
        baseUrl = "https://templecomic.com"
        versionId = 3
    }

    deeplink {
        path("/comic/..*")
    }
}

dependencies {
    implementation(project(":lib:cronet"))
}
