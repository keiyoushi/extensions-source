import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Toonkor"
    versionCode = 15
    contentWarning = ContentWarning.MIXED

    deeplink {
        path("/..*")
    }

    source {
        lang = "ko"
        baseUrl {
            mirrors(
                "툰코" to "https://019.toonkor.net",
                "펀비" to "https://019.funbe.org",
            )
        }
    }
}
