import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "NetTruyenS (unoriginal)"
    versionCode = 1
    contentWarning = ContentWarning.MIXED
    theme = "wpcomics"

    source {
        lang = "vi"
        baseUrl {
            custom("https://nettruyen17s.com")
        }
    }
}
