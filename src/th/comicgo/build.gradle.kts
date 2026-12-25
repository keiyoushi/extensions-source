import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "ComicGo"
    versionCode = 0
    contentWarning = ContentWarning.MIXED

    source {
        lang = "th"
        baseUrl = "https://comicgo.to"
    }

    deeplink {
        path("/comic/..*")
        path("/read/..*")
    }
}
