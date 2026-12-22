import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Mangaraw.ai"
    versionCode = 0
    contentWarning = ContentWarning.MIXED

    source {
        lang = "ja"
        baseUrl = "https://mangaraw.ai"
    }

    deeplink {
        host("mangaraw.ai")
        host("www.mangaraw.ai")
        path("/manga/..*")
    }
}
