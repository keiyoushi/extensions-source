import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Scan VF"
    versionCode = 0
    contentWarning = ContentWarning.SAFE
    theme = "mmrcms"

    source {
        lang = "fr"
        baseUrl = "https://www.scan-vf.net"
    }
}
