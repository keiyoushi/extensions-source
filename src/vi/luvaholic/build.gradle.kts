import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Luvaholic"
    versionCode = 5
    contentWarning = ContentWarning.SAFE

    source {
        lang = "vi"
        baseUrl {
            custom("https://luvaholic.website")
        }
    }

    deeplink {
        path("/..*")
    }
}

dependencies {
    implementation(project(":lib:webshield"))
}
