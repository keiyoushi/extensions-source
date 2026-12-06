import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "DocTruyen3Q"
    versionCode = 33
    contentWarning = ContentWarning.MIXED
    theme = "wpcomics"

    source {
        lang = "vi"
        baseUrl {
            custom("https://doctruyen3qhub.club")
        }
    }
}
