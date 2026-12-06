import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Elf Toon"
    versionCode = 4
    contentWarning = ContentWarning.SAFE
    theme = "vinetheme"

    source {
        lang = "en"
        baseUrl = "https://elftoon.net"
        versionId = 2
    }
}
