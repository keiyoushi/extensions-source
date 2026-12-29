import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "MangaMikan (unoriginal)"
    versionCode = 0
    contentWarning = ContentWarning.SAFE

    source {
        lang = "en"
        baseUrl = "https://mangamikan.com"
    }

    deeplink {
        path("/title/..*")
        path("/read/..*")
    }
}
