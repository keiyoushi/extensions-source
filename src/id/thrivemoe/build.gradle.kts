import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Thrive.moe"
    versionCode = 0
    contentWarning = ContentWarning.MIXED

    source {
        baseUrl = "https://thrive.moe"
        lang = "id"
    }

    deeplink {
        path("/title/..*")
        path("/read/..*")
    }
}
