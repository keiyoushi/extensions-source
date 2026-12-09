import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Web Fandom"
    versionCode = 1
    contentWarning = ContentWarning.SAFE

    source {
        baseUrl = "https://webfandom.ru"
        lang = "ru"
    }

    deeplink {
        path("/publications/..*")
    }
}
