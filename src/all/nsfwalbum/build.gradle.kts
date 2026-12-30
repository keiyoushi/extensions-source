import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "NSFWalbum"
    versionCode = 0
    contentWarning = ContentWarning.NSFW

    source {
        lang = "all"
        baseUrl = "https://nsfwalbum.com"
    }

    deeplink {
        path("/album/..*")
        path("/photo/..*")
        path("/search/..*")
    }
}
