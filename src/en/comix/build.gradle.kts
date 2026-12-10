import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Comix"
    versionCode = 70
    contentWarning = ContentWarning.MIXED

    source {
        lang = "en"
        baseUrl {
            mirrors(
                "https://comix.li",
                "https://comix.ws",
                "https://comix.st",
            )
        }
    }

    deeplink {
        host("comix.li")
        host("www.comix.li")
        host("comix.ws")
        host("www.comix.ws")
        host("comix.st")
        host("www.comix.st")
        host("comix.to")
        host("www.comix.to")
        path("/title/..*")
    }
}

dependencies {
    implementation(project(":lib:cronet"))
}
