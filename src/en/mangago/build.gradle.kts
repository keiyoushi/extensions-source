import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Mangago"
    versionCode = 47
    contentWarning = ContentWarning.MIXED

    source {
        lang = "en"
        baseUrl = "https://www.mangago.me"
    }

    deeplink {
        host("www.mangago.me")
        host("mangago.me")
        path("/read-manga/..*")
    }
}
