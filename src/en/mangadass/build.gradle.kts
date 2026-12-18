import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Manga Dass"
    versionCode = 58
    contentWarning = ContentWarning.MIXED
    theme = "yiimadara"

    source {
        lang = "en"
        baseUrl = "https://mangadass.com"
    }

    deeplink {
        path("/manga/..*")
    }
}
