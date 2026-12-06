import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Slept Manga"
    versionCode = 4
    contentWarning = ContentWarning.SAFE

    source {
        lang = "tr"
        baseUrl = "https://sleptmanga.com.tr"
    }

    deeplink {
        path("/manhwa/..*")
        path("/manga/..*")
        path("/manhua/..*")
    }
}
