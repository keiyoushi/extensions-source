import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Oakokho Books"
    versionCode = 0
    contentWarning = ContentWarning.SAFE

    source {
        lang = "as"
        baseUrl = "https://books.oakokho.com"
    }

    deeplink {
        path("/book/")
    }
}
