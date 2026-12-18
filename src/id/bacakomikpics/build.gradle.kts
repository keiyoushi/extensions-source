import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "BacaKomik.pics"
    versionCode = 1
    contentWarning = ContentWarning.NSFW

    source {
        lang = "id"
        baseUrl = "https://bacakomik.pics"
    }

    deeplink {
        path("/series/..*")
    }
}
