import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Aethon Webcomics"
    versionCode = 1
    contentWarning = ContentWarning.SAFE

    source {
        baseUrl = "https://aethonwebcomics.com"
        lang = "en"
    }

    deeplink {
        path("/webcomics/..*")
        path("/comic-episode/..*")
    }
}
