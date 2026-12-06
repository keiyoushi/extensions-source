import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "SinhSieuSao"
    versionCode = 4
    contentWarning = ContentWarning.NSFW

    source {
        lang = "vi"
        baseUrl {
            custom("https://sinhsieusao.com")
        }
    }

    deeplink {
        path("/works/..*")
    }
}
