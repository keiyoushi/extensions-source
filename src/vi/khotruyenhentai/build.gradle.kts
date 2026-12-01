import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "KhoTruyen Hentai"
    versionCode = 1
    contentWarning = ContentWarning.NSFW
    libVersion = "1.6"
    theme = "khotruyen"

    source {
        lang = "vi"
        baseUrl {
            custom("https://khotruyen.site")
        }
    }
}
