import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Jmanga"
    versionCode = 10
    contentWarning = ContentWarning.MIXED
    theme = "mangareader"

    source {
        lang = "ja"
        baseUrl {
            custom("https://jmanga.review")
        }
    }
}
