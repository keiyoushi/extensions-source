import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "TopManga"
    versionCode = 1
    contentWarning = ContentWarning.MIXED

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
