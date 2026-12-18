import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "ILikeComix"
    versionCode = 2
    contentWarning = ContentWarning.NSFW

    source {
        lang = "en"
        baseUrl = "https://ilikecomix.com"
    }
}
