import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "TruyenQQ"
    versionCode = 26
    contentWarning = ContentWarning.SAFE

    source {
        lang = "vi"
        baseUrl {
            custom("https://truyenqqko.com")
        }
    }

    deeplink {
        path("/truyen-tranh/..*")
    }
}
