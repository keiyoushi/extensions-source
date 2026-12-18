import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Học Viện 2Ten"
    versionCode = 5
    contentWarning = ContentWarning.NSFW

    source {
        lang = "vi"
        baseUrl {
            custom("https://hv2tcomics.net")
        }
    }

    deeplink {
        path("/truyen/..*")
    }
}

dependencies {
    implementation(project(":lib:imagedecoder"))
}
