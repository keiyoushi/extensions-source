import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "HentaiRead.io"
    versionCode = 2
    contentWarning = ContentWarning.NSFW
    theme = "hentaireadio"

    source {
        lang = "en"
        baseUrl = "https://hentairead.io"
    }
}
