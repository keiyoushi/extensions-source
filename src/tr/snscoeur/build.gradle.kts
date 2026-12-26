import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "SNSCOEUR"
    versionCode = 0
    contentWarning = ContentWarning.MIXED
    theme = "zeistmanga"

    source {
        lang = "tr"
        baseUrl = "https://snscoeurturkey.blogspot.com"
    }
}
