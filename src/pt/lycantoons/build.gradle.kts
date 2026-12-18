import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Lycan Toons"
    versionCode = 4
    contentWarning = ContentWarning.SAFE

    source {
        lang = "pt-BR"
        baseUrl = "https://lycantoons.com"
    }

    deeplink {
        path("/series/..*")
    }
}
