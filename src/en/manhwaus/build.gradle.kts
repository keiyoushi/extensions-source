import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "ManhwaUS"
    versionCode = 1
    contentWarning = ContentWarning.NSFW
    theme = "yiimadara"

    source {
        lang = "en"
        baseUrl = "https://manhwaus.net"
    }

    deeplink {
        path("/webtoon/..*")
    }
}
