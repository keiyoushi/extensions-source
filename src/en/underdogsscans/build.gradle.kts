import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "UnderDogs Scans"
    versionCode = 0
    contentWarning = ContentWarning.MIXED

    source {
        lang = "en"
        baseUrl = "https://underdogsscan.com"
    }

    deeplink {
        path("/series/..*")
        path("/read/..*")
    }
}
