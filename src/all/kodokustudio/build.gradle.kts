import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Kodoku Studio"
    versionCode = 60
    contentWarning = ContentWarning.MIXED

    source {
        lang = "all"
        baseUrl = "https://kodokustudio.com"
        versionId = 2
    }

    deeplink {
        path("/manhwa/..*")
        path("/read/..*")
    }
}
