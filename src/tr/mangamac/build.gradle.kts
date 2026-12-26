import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "MangaMAC"
    versionCode = 3
    contentWarning = ContentWarning.SAFE

    source {
        lang = "tr"
        baseUrl = "https://mangamac.com"
    }

    deeplink {
        path("/manga/..*")
        path("/webtoon/..*")
        path("/oku/..*")
        path("/oku-webtoon/..*")
    }
}

dependencies {
    implementation(project(":lib:webshield"))
}
