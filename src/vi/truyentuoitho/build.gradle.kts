import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "TruyenTuoiTho"
    versionCode = 8
    contentWarning = ContentWarning.SAFE
    theme = "madara"

    source {
        lang = "vi"
        baseUrl = "https://truyentuoitho.com"
    }
}
