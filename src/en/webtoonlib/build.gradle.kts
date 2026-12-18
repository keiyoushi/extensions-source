import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "WebtoonLib"
    versionCode = 2
    contentWarning = ContentWarning.MIXED

    source {
        baseUrl = "https://webtoonlib.to"
        lang = "en"
    }

    deeplink {
        path("/series/..*")
    }
}

dependencies {
    implementation(project(":lib:imagedecoder"))
}
