import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Hentai ITA"
    versionCode = 1
    contentWarning = ContentWarning.NSFW

    source {
        lang = "it"
        baseUrl = "https://hentai-ita.net"
    }

    deeplink {
        path("/..*")
    }
}
