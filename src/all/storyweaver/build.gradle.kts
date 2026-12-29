import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "StoryWeaver"
    versionCode = 0
    contentWarning = ContentWarning.SAFE

    source {
        lang = "all"
        baseUrl = "https://storyweaver.org.in"
    }

    deeplink {
        path("/[a-z-]+/stories/..*")
        path("/stories/..*")
    }
}
