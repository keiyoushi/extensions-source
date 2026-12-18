import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "FoamGirl"
    versionCode = 1
    contentWarning = ContentWarning.NSFW

    source {
        lang = "all"
        baseUrl = "https://foamgirl.net"
    }
}
