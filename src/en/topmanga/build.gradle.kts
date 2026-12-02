import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "TopManga"
    versionCode = 1
    contentWarning = ContentWarning.MIXED
    libVersion = "1.6"

    source {
        lang = "en"
        baseUrl {
            mirrors(
                "https://topmanga.world",
                "https://topmanga.click",
                "https://topmanga.top",
            )
        }
    }

    deeplink {
        path("/manga/..*")
    }
}
