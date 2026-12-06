import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Mangahub"
    versionCode = 26
    contentWarning = ContentWarning.MIXED

    source {
        baseUrl {
            custom("https://mangahub.ru")
        }
        lang = "ru"
    }

    deeplink {
        path("/title/..*")
    }
}
