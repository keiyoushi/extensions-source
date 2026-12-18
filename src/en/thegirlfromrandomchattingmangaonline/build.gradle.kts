import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "The Girl from Random Chatting Manga Online"
    versionCode = 3
    contentWarning = ContentWarning.SAFE

    source {
        baseUrl = "https://thegirlfromrandomchatting.com"
        lang = "en"
    }
}
