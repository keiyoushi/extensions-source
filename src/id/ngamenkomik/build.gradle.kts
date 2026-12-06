import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "NgamenKomik"
    versionCode = 1
    contentWarning = ContentWarning.SAFE
    theme = "zeistmanga"

    source {
        lang = "id"
        baseUrl = "https://ngamenkomik05.blogspot.com"
    }
}
