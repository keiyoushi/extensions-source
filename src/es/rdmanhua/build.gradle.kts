import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "RDManhua"
    versionCode = 0
    contentWarning = ContentWarning.MIXED

    source {
        lang = "es"
        baseUrl = "https://rdmanhua.com"
    }

    deeplink {
        path("/manga/..*")
    }
}
