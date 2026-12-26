import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "KhoTruyen"
    versionCode = 2
    contentWarning = ContentWarning.MIXED

    source {
        lang = "vi"
        baseUrl {
            custom("https://khotruyen.site")
        }
    }

    deeplink {
        path("/truyen/..*")
    }
}
