import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Nichtlustig"
    versionCode = 0
    contentWarning = ContentWarning.SAFE

    source {
        lang = "de"
        baseUrl = "https://joscha.com"
    }

    deeplink {
        path("/nichtlustig/..*")
    }
}
