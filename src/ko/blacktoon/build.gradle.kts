import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "BlackToon"
    versionCode = 3
    contentWarning = ContentWarning.MIXED

    source {
        name = "블랙툰"
        lang = "ko"
        baseUrl {
            custom("https://blacktoon426.com")
        }
    }
}
