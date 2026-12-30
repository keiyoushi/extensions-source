import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Luminare Translations"
    versionCode = 3
    contentWarning = ContentWarning.SAFE

    source {
        lang = "en"
        baseUrl = "https://luminaretranslations.com"
    }

    deeplink {
        path("/series/..*")
    }
}
