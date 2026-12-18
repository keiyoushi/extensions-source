import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Hattori Manga"
    versionCode = 1
    contentWarning = ContentWarning.NSFW

    source {
        lang = "tr"
        baseUrl = "https://hattorimanga.net"
        versionId = 2
    }

    deeplink {
        host("hattorimanga.net")
        path("/manga/..*")
    }
}
