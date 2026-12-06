import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Utifa"
    versionCode = 1
    contentWarning = ContentWarning.MIXED

    source {
        lang = "zh"
        baseUrl = "https://bx.yaimer.com"
    }

    deeplink {
        path("/manga/detail/..*")
    }
}
