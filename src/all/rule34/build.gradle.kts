import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Rule34"
    versionCode = 0
    contentWarning = ContentWarning.NSFW

    source {
        baseUrl = "https://rule34.xxx"
        lang = "all"
    }

    deeplink {
        path("/index.php")
    }
}
