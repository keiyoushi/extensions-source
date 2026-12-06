import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "SuicaoDex"
    versionCode = 3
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
