import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "ARESManga"
    versionCode = 34
    contentWarning = ContentWarning.MIXED

    source {
        baseUrl = "https://fl-ares.com"
        lang = "ar"
        id = 230017529540228175L
    }

    deeplink {
        path("/manga/..*")
    }
}
