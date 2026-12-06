import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "One Punch Man Online"
    versionCode = 4
    contentWarning = ContentWarning.SAFE
    theme = "solomanga"

    source {
        lang = "en"
        baseUrl = "https://w21.1punchman.com"
    }
}
