import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "MeDamTruyen"
    versionCode = 14
    contentWarning = ContentWarning.MIXED
    theme = "koi"

    source {
        lang = "vi"
        baseUrl {
            custom("https://saytongtaii.site")
        }
    }
}
