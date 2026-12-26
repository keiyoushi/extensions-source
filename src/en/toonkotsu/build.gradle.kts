import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Toonkotsu"
    versionCode = 12
    contentWarning = ContentWarning.MIXED

    source {
        lang = "en"
        baseUrl = "https://toonkotsu.com"
    }

    deeplink {
        path("/manga/..*")
        path("/read/..*")
        path("/title/..*")
        path("/tag/..*")
        path("/tags/..*")
        path("/author/..*")
        path("/group/..*")
    }
}

dependencies {
    implementation(project(":lib:imagedecoder"))
}
