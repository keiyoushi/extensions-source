import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Tempest Manga"
    versionCode = 6
    contentWarning = ContentWarning.MIXED

    source {
        lang = "tr"
        baseUrl = "https://mangatempest.com"
        id = 8286382933548342026
    }

    deeplink {
        path("/manga/..*")
        path("/read/..*")
    }
}

dependencies {
    implementation(project(":lib:ece"))
}
