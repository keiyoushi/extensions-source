import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "ViHentai"
    versionCode = 7
    contentWarning = ContentWarning.NSFW

    source {
        lang = "vi"
        baseUrl {
            mirrors(
                "https://vi-hentai.moe",
                "https://vi-hentai.pro",
            )
        }
    }

    deeplink {
        path("/truyen/.*")
    }
}
