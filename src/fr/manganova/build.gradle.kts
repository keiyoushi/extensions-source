import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "MangaNova"
    versionCode = 3
    contentWarning = ContentWarning.SAFE

    source {
        lang = "fr"
        baseUrl = "https://www.manga-nova.com"
    }

    deeplink {
        host("www.manga-nova.com")
        path("/lecture-en-ligne/..*")
        path("/manga/..*")
    }
}
