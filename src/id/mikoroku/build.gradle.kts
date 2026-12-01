import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "MikoRoku"
    versionCode = 24
    contentWarning = ContentWarning.MIXED
    libVersion = "1.6"

    source {
        lang = "id"
        baseUrl {
            mirrors(
                "https://mikoroku.com",
                "https://mikoroku.top",
            )
        }
        versionId = 3
    }

    deeplink {
        host("mikoroku.com")
        host("www.mikoroku.com")
        host("mikoroku.top")
        host("www.mikoroku.top")
        path("/series/..*")
        path("/manga/..*")
    }
}

dependencies {
    implementation(project(":lib:firestore"))
}
