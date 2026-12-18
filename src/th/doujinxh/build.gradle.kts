import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Doujinx-H"
    theme = "madara"
    versionCode = 0
    contentWarning = ContentWarning.NSFW

    source {
        baseUrl = "https://doujinx-h.com"
        lang = "th"
    }
}
