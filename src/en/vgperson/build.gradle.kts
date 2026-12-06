import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "vgperson"
    versionCode = 9
    contentWarning = ContentWarning.SAFE

    source {
        lang = "en"
        baseUrl = "https://vgperson.com"
    }

    deeplink {
        path("/other/mangaviewer.php")
    }
}
