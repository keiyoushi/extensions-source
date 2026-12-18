import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "PandaToons"
    versionCode = 1
    contentWarning = ContentWarning.MIXED

    source {
        lang = "ko"
        baseUrl = "https://pandatoons.com"
    }

    deeplink {
        path("/manhwa/..*")
        path("/read/..*")
    }
}
