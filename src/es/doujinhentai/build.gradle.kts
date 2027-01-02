import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "DoujinHentai"
    versionCode = 3
    contentWarning = ContentWarning.NSFW

    source {
        lang = "es"
        baseUrl = "https://doujinhentai.net"
    }

    deeplink {
        path("/manga-hentai/..*")
    }
}
