import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "KiraKira"
    versionCode = 6
    contentWarning = ContentWarning.SAFE

    source {
        lang = "vi"
        baseUrl {
            custom("https://truyenkira.net")
        }
    }

    deeplink {
        path("/comics/..*")
        path("/chapters/..*")
    }
}
