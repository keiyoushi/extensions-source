import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Dua Leo Truyen"
    versionCode = 42
    contentWarning = ContentWarning.NSFW

    source {
        name = "Dưa Leo Truyện"
        lang = "vi"
        baseUrl {
            custom("https://dualeotruyentj.com")
        }
    }

    deeplink {
        path("/truyen-tranh/..*")
    }
}
