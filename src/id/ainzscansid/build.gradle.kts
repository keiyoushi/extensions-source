import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Ainz Scans ID"
    versionCode = 2
    contentWarning = ContentWarning.SAFE
    theme = "loneseal"

    deeplink {
        host("ainzscans01.com")
        host("v1.ainzscans.uk")
        host("v3.ainzscans01.com")
        path("/comic/..*")
    }

    source {
        lang = "id"
        baseUrl {
            custom("https://v1.ainzscans.uk")
        }
    }
}
