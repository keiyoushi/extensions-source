import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Hatsu"
    versionCode = 1
    contentWarning = ContentWarning.MIXED

    source {
        lang = "id"
        baseUrl = "https://new.hatsu.to"
    }

    deeplink {
        host("new.hatsu.to")
        host("hatsu.to")
        path("/manga/..*")
    }
}
