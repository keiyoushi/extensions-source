import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Manga24"
    theme = "madara"
    versionCode = 0
    contentWarning = ContentWarning.NSFW

    source {
        name = "망가24"
        lang = "ko"
        baseUrl = "https://ko.manga24.net"
    }
}
