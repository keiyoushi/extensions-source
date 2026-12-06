import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Toonkotsu"
    versionCode = 7
    contentWarning = ContentWarning.MIXED

    source {
        lang = "en"
        baseUrl = "https://toonkotsu.com"
    }

    deeplink {
        path("/title/..*")
        path("/author/..*")
        path("/tag/..*")
        path("/year/..*")
        path("/group/..*")
    }
}
