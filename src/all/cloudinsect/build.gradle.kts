import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "CloudInsect"
    versionCode = 1
    contentWarning = ContentWarning.SAFE

    listOf("en", "fr", "zh", "zh-Hant", "ja", "ko", "pt-BR", "ru", "es", "ar").forEach { language ->
        source {
            lang = language
            baseUrl = "https://cloudinsect.com"
        }
    }

    deeplink {
        host("cloudinsect.com")
        host("www.cloudinsect.com")
        path("/.*")
    }
}
