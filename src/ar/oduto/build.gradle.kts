import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Oduto"
    versionCode = 2
    contentWarning = ContentWarning.SAFE

    source {
        baseUrl = "https://nb19u.blogspot.com"
        lang = "ar"
    }
}
