import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Manhwa18.net"
    versionCode = 2
    contentWarning = ContentWarning.NSFW

    source {
        name = "Manhwa18.Net"
        lang = "en"
        baseUrl = "https://manhwa18.net"
        versionId = 2
    }
}
