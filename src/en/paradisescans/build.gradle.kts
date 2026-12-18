import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Paradise Scans"
    versionCode = 25
    contentWarning = ContentWarning.NSFW

    source {
        lang = "en"
        baseUrl = "https://paradisescans.com"
        id = 5928300995303689257L
    }

    deeplink {
        path("/series/..*")
    }
}
