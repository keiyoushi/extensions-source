import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "NexusScanlation"
    versionCode = 9
    contentWarning = ContentWarning.NSFW

    source {
        lang = "es"
        baseUrl = "https://nexusscanlation.com"
    }

    deeplink {
        host("nexusscanlation.com")
        host("www.nexusscanlation.com")
        path("/series/..*")
    }
}

dependencies {
    implementation(project(":lib:ece"))
}
