import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "ManhwaRead"
    versionCode = 2
    contentWarning = ContentWarning.MIXED

    source {
        lang = "en"
        baseUrl {
            mirrors(
                "https://manhwaread.com",
                "https://manhwaread.org",
            )
        }
    }

    deeplink {
        host("manhwaread.com")
        host("manhwaread.org")
        path("/manhwa/..*")
    }
}
