import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "PIE COMICS"
    versionCode = 1
    contentWarning = ContentWarning.SAFE

    source {
        lang = "ja"
        baseUrl = "https://comics.pie.co.jp"
    }

    deeplink {
        path("/series/..*")
    }

    deeplink {
        host("www.yondemill.jp")
        host("yondemill.jp")
        path("/contents/..*")
    }
}

dependencies {
    implementation(project(":lib:speedbinb"))
}
