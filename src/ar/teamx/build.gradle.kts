import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Team X"
    versionCode = 37
    contentWarning = ContentWarning.SAFE

    source {
        lang = "ar"
        baseUrl {
            custom("https://fareeqx.com")
        }
    }

    deeplink {
        path("/series/..*")
    }
}
