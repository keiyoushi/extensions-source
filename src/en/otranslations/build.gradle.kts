import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "O Translations"
    versionCode = 0
    contentWarning = ContentWarning.SAFE

    source {
        baseUrl = "https://otl.moe"
        lang = "en"
    }

    deeplink {
        path("/series/..*")
        path("/read/..*")
    }
}
