import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Mangakakalot"
    versionCode = 11
    contentWarning = ContentWarning.MIXED
    theme = "mangabox"

    source {
        lang = "en"
        baseUrl {
            mirrors(
                "" to "https://www.mangagoku.com",
                "www.mangakakalove.com (legacy)" to "https://www.mangakakalove.com",
            )
        }
    }
}
