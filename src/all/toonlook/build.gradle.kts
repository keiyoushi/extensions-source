import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "ToonLook"
    versionCode = 3
    contentWarning = ContentWarning.NSFW

    listOf("all", "zh", "en").forEach { language ->
        source {
            baseUrl = "https://toonlook.com"
            lang = language
        }
    }

    deeplink {
        path("/manhwa/..*")
    }
}

dependencies {
    implementation(project(":lib:imagedecoder"))
}
