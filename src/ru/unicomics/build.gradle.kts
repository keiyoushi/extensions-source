import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "UniComics"
    versionCode = 14
    contentWarning = ContentWarning.SAFE

    source {
        lang = "ru"
        baseUrl = "https://unicomics.ru"
    }

    deeplink {
        host("unicomics.ru")
        path("/comics/series/..*")
    }
}
