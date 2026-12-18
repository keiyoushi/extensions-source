import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "MikuDoujin"
    versionCode = 9
    contentWarning = ContentWarning.NSFW

    source {
        lang = "th"
        baseUrl {
            custom("https://miku-doujin.com")
        }
    }

    deeplink {
        path("/..*")
    }
}
