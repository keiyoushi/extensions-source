import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Assam Archive"
    versionCode = 0
    contentWarning = ContentWarning.SAFE

    source {
        lang = "as"
        baseUrl = "https://assamarchive.org"
    }

    deeplink {
        path("/archive/view/..*")
        path("/reader/..*")
    }
}
