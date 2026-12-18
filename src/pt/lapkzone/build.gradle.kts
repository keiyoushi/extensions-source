import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Lapkzone"
    versionCode = 1
    contentWarning = ContentWarning.NSFW

    source {
        lang = "pt-BR"
        baseUrl = "https://lapkzone.com"
    }

    deeplink {
        path("/..*")
    }
}
