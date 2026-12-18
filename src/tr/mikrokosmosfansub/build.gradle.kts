import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Mikrokosmos Fansub"
    versionCode = 19
    contentWarning = ContentWarning.NSFW

    source {
        lang = "tr"
        baseUrl = "https://mikrokosmos.fans"
        versionId = 2
    }
}
