import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Story About Us"
    versionCode = 2
    contentWarning = ContentWarning.NSFW

    source {
        lang = "id"
        baseUrl = "https://storyabout-us.com"
    }

    deeplink {
        path("/chapter.html.*")
    }
}

dependencies {
    implementation(project(":lib:pdf"))
}
