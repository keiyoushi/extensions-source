import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "HongTraTeam"
    versionCode = 1
    contentWarning = ContentWarning.MIXED
    theme = "madara"

    source {
        lang = "vi"
        baseUrl {
            custom("https://hongtrateam.com")
        }
    }

    deeplink {
        path("/truyen/..*")
    }
}
