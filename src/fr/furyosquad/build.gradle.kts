import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "FuryoSquad"
    versionCode = 1
    contentWarning = ContentWarning.SAFE

    source {
        lang = "fr"
        baseUrl = "https://www.furyosociety.com"
    }

    deeplink {
        host("www.furyosociety.com")
        host("furyosociety.com")
        path("/series/.*")
        path("/read/.*")
    }
}
