import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Sadscans"
    versionCode = 4
    contentWarning = ContentWarning.SAFE

    source {
        lang = "tr"
        baseUrl = "https://sadscans.net"
    }

    deeplink {
        path("/seriler/..*")
        path("/reader/..*")
    }
}

dependencies {
    implementation(project(":lib:webviewpatch"))
}
