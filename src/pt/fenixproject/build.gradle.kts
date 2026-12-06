import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Fenix Project"
    versionCode = 60
    contentWarning = ContentWarning.NSFW

    source {
        lang = "pt-BR"
        baseUrl = "https://fenixproject.website"
    }

    deeplink {
        path("/manga/..*")
    }
}
