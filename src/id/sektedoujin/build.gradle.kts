import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Sekte Doujin"
    versionCode = 9
    contentWarning = ContentWarning.NSFW

    source {
        lang = "id"
        baseUrl = "https://sektedoujin.cc"
    }
}
