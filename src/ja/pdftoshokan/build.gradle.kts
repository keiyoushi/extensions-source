import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "PDF Toshokan"
    versionCode = 0
    contentWarning = ContentWarning.NSFW

    source {
        lang = "ja"
        baseUrl = "https://pdftoshokan.com"
    }

    deeplink {
        path("/manga/..*")
    }
}

dependencies {
    implementation(project(":lib:cronet"))
}
