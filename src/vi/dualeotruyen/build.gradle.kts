import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Dua Leo Truyen"
    versionCode = 43
    contentWarning = ContentWarning.NSFW

    source {
        name = "Dưa Leo Truyện"
        lang = "vi"
        baseUrl {
            custom("https://dualeotruyenzp.com")
        }
    }

    deeplink {
        path("/truyen-tranh/..*")
    }
}
