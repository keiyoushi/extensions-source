import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Dua Leo Truyen"
    versionCode = 45
    contentWarning = ContentWarning.NSFW

    source {
        name = "Dưa Leo Truyện"
        lang = "vi"
        baseUrl {
            custom("https://dualeotruyenil.com")
        }
    }

    deeplink {
        path("/truyen-tranh/..*")
    }
}
