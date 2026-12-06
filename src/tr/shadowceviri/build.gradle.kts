import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Shadow Çeviri"
    versionCode = 1
    contentWarning = ContentWarning.SAFE
    theme = "zeistmanga"

    source {
        lang = "tr"
        baseUrl = "https://shadowceviri.blogspot.com"
    }
}
