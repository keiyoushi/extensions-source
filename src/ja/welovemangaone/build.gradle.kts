import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Love4u"
    versionCode = 1
    contentWarning = ContentWarning.MIXED
    theme = "fmreader"

    source {
        lang = "ja"
        baseUrl = "https://love4u.net"
        id = 1647179844716143786L
    }
}
