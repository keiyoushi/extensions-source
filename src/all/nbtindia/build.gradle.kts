import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "NBT India"
    versionCode = 0
    contentWarning = ContentWarning.SAFE

    listOf("en", "hi").forEach { langCode ->
        source {
            lang = langCode
            baseUrl = "https://www.nbtindia.gov.in"
        }
    }

    deeplink {
        path("/e-books/web/..*")
    }
}
