import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Truyen18"
    versionCode = 5
    contentWarning = ContentWarning.NSFW

    source {
        lang = "vi"
        baseUrl {
            custom("https://truyen18.co")
        }
    }

    deeplink {
        path("/doc-truyen/..*")
    }
}
