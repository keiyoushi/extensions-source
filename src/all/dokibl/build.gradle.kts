import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "DokiBL"
    pkgName = "id.blkomik"
    versionCode = 13
    contentWarning = ContentWarning.NSFW

    source {
        baseUrl = "https://dokibl.com"
        lang = "en"
    }

    source {
        baseUrl = "https://dokibl.com/id"
        lang = "id"
        id = 6821940844924519060
    }

    deeplink {
        path("/manga-..*")
        path("/id/komik-..*")
    }
}
