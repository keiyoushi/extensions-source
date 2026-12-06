import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Nude-Moon"
    versionCode = 33
    contentWarning = ContentWarning.NSFW

    source {
        baseUrl {
            custom("https://nude-moon.org")
        }
        lang = "ru"
    }

    deeplink {
        path("/..*--..*\\.html")
    }
}
