import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Questionable Content"
    versionCode = 2
    contentWarning = ContentWarning.SAFE

    source {
        lang = "en"
        baseUrl = "https://www.questionablecontent.net"
    }
}

dependencies {

    implementation(project(":lib:textinterceptor"))
}
