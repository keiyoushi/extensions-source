import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "3asq"
    versionCode = 5
    contentWarning = ContentWarning.SAFE
    theme = "madara"

    source {
        name = "مانجا العاشق"
        lang = "ar"
        baseUrl {
            custom("https://3asq.online")
        }
    }
}
