import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "HentaiThai.net"
    versionCode = 1
    contentWarning = ContentWarning.NSFW

    source {
        lang = "th"
        baseUrl = "https://hentaithai.net"
    }
}
