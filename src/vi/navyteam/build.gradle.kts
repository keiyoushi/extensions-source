import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "NavyTeam"
    versionCode = 4
    contentWarning = ContentWarning.MIXED

    source {
        lang = "vi"
        baseUrl {
            custom("https://navyteams.com")
        }
    }

    deeplink {
        path("/truyen/..*")
    }
}
