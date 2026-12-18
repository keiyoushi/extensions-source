import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "HentaiThai"
    versionCode = 2
    contentWarning = ContentWarning.NSFW
    theme = "hentaithai"

    source {
        lang = "th"
        baseUrl = "https://hentaithai.com"
    }
}
