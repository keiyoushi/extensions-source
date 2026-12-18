import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Soul Scans"
    versionCode = 3
    contentWarning = ContentWarning.SAFE
    theme = "loneseal"

    source {
        baseUrl = "https://s2.soulscans.fit"
        lang = "id"
    }
}
