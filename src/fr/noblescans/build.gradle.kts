import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Noble Scans"
    theme = "blossomscans"
    versionCode = 0
    contentWarning = ContentWarning.NSFW

    source {
        lang = "fr"
        baseUrl = "https://noble-scans.com"
    }

    deeplink {
        host("noble-scans.com")
        host("www.noble-scans.com")
        path("/serie/..*")
    }
}
