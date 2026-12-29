import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "SuicaoDex"
    versionCode = 4
    contentWarning = ContentWarning.MIXED

    source {
        lang = "vi"
        baseUrl {
            custom("https://suicaodex.com")
        }
    }

    deeplink {
        path("/manga/..*")
        path("/chapter/..*")
    }
}
