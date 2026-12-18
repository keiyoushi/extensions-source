import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "VinaHentai"
    versionCode = 25
    contentWarning = ContentWarning.NSFW

    source {
        lang = "vi"
        baseUrl {
            custom("https://vinahentai.love")
        }
    }

    deeplink {
        path("/truyen-hentai/..*")
    }
}
