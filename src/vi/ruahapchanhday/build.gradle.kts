import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Rùa Hấp Chanh Dây"
    theme = "madara"
    versionCode = 0
    contentWarning = ContentWarning.MIXED

    source {
        baseUrl = "https://ruahapchanhday2.com"
        lang = "vi"
    }
}
