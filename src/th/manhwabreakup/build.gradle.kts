import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "ManhwaBreakup"
    versionCode = 0
    contentWarning = ContentWarning.SAFE
    theme = "madara"

    source {
        lang = "th"
        baseUrl = "https://www.manhwabreakup.com"
    }
}

dependencies {

    implementation(project(":lib:unpacker"))
}
