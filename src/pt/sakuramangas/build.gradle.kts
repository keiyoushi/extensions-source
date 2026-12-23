import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Sakura Mangás"
    versionCode = 6
    contentWarning = ContentWarning.NSFW

    source {
        lang = "pt-BR"
        baseUrl = "https://sakuramangas.org"
    }

    deeplink {
        path("/obras/..*")
    }
}

dependencies {
    implementation(project(":lib:webviewpatch"))
}
