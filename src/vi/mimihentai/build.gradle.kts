import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "MiMiHentai"
    versionCode = 10
    contentWarning = ContentWarning.NSFW

    source {
        lang = "vi"
        baseUrl {
            custom("https://mimihentai.net")
        }
    }

    deeplink {
        path("/truyen/..*")
    }
}
