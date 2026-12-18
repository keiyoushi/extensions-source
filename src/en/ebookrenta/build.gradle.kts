import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "EbookRenta"
    versionCode = 5
    contentWarning = ContentWarning.MIXED

    source {
        baseUrl = "https://www.ebookrenta.com"
        lang = "en"
    }
}
