import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Otakusic"
    versionCode = 5
    contentWarning = ContentWarning.MIXED

    source {
        lang = "vi"
        baseUrl {
            custom("https://otakusic.com")
        }
    }

    deeplink {
        path("/chi-tiet/..*")
        path("/doc-truyen/..*")
    }
}
