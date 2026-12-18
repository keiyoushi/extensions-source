import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Dokiraw"
    versionCode = 20
    contentWarning = ContentWarning.MIXED

    source {
        lang = "ja"
        baseUrl {
            custom("https://dokiraw.quest")
        }
    }

    deeplink {
        path("/manga/..*")
    }
}
