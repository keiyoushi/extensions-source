import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "JabraScan"
    versionCode = 4
    contentWarning = ContentWarning.MIXED

    source {
        lang = "es"
        baseUrl = "https://jabrascan.net"
    }

    // Works and chapters are pages of the home page: /#<work> and /#<work>/Chapter<number>
    deeplink {
        path("/")
    }
}

dependencies {
    implementation(project(":lib:pdf"))
}
