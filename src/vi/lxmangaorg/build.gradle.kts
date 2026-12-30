import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "LxManga.org (unoriginal)"
    versionCode = 3
    contentWarning = ContentWarning.NSFW

    source {
        lang = "vi"
        baseUrl {
            custom("https://lxmanga.org")
        }
    }

    deeplink {
        path("/..*\\.html")
    }
}
