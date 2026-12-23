import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Gelbooru"
    versionCode = 0
    contentWarning = ContentWarning.NSFW

    source {
        lang = "all"
        baseUrl = "https://gelbooru.com"
    }

    deeplink {
        path("/index.php")
    }
}
