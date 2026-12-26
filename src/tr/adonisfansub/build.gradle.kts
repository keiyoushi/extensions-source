import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Adonis Fansub"
    versionCode = 53
    contentWarning = ContentWarning.SAFE

    source {
        lang = "tr"
        baseUrl = "https://manga.adonisfansub.com"
    }

    deeplink {
        path("/..*")
    }
}
