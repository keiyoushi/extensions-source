import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "XOXO Comics"
    versionCode = 6
    contentWarning = ContentWarning.SAFE
    theme = "wpcomics"

    source {
        lang = "en"
        baseUrl = "https://xoxocomic.com"
    }
}
