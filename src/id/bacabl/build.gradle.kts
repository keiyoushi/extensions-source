import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "BacaBl"
    versionCode = 1
    contentWarning = ContentWarning.NSFW

    source {
        baseUrl = "https://bacabl.net"
        lang = "id"
    }

    deeplink {
        path("/manga/..*")
    }
}
