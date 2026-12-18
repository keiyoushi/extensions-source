import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Hiveworks Comics"
    versionCode = 4
    contentWarning = ContentWarning.SAFE

    source {
        lang = "en"
        baseUrl = "https://hiveworkscomics.com"
    }
}
