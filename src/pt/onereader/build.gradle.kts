import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "OneReader"
    versionCode = 5
    contentWarning = ContentWarning.MIXED

    source {
        lang = "pt-BR"
        baseUrl = "https://onereader.net"
    }

    deeplink {
        path("/obra")
        path("/leitor")
    }
}

dependencies {
    implementation(project(":lib:ece"))
}
