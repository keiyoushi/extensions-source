import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Inkwell"
    versionCode = 3
    contentWarning = ContentWarning.MIXED

    source {
        lang = "en"
        baseUrl = "https://inkwelt.xyz"
    }

    source {
        lang = "id"
        baseUrl = "https://inkwelt.xyz"
    }

    deeplink {
        path("/title/..*")
        path("/read/..*")
        path("/author")
    }
}
