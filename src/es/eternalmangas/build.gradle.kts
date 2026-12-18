import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "EternalMangas"
    versionCode = 32
    contentWarning = ContentWarning.MIXED

    source {
        baseUrl = "https://eternalmangas.org"
        lang = "es"
        versionId = 2
    }

    deeplink {
        path("/series/..*")
    }
}
