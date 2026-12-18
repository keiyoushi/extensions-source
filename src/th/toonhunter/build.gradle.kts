import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "ToonHunter"
    theme = "mangathemesia"
    versionCode = 0
    contentWarning = ContentWarning.NSFW

    source {
        baseUrl = "https://toonhunter.com"
        lang = "th"
    }
}
