import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Guoman8"
    versionCode = 0
    contentWarning = ContentWarning.MIXED

    source {
        name = "国漫吧"
        lang = "zh"
        baseUrl = "https://www.guoman8.cc"
    }

    deeplink {
        host("www.guoman8.cc")
        host("guoman8.cc")
        host("m.guoman8.cc")
        for (digit in 1..9) {
            path("/$digit.*")
        }
    }
}

dependencies {
    implementation(project(":lib:unpacker"))
}
