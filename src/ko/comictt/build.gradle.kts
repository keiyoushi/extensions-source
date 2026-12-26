import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Comictt (unoriginal)"
    versionCode = 0
    contentWarning = ContentWarning.MIXED
    theme = "ddtoon"

    source {
        name = "코믹툰툰 (unoriginal)"
        lang = "ko"
        baseUrl {
            custom("https://comictt12.com")
        }
    }
}
