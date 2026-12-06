import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "SangChanhTeam"
    versionCode = 0
    contentWarning = ContentWarning.SAFE
    theme = "initmanga"

    source {
        lang = "vi"
        baseUrl {
            custom("https://sangchanhteam.com")
        }
    }

    deeplink {
        path("/truyen/..*")
    }
}
