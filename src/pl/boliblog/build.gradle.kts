import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Boli Blog"
    versionCode = 0
    contentWarning = ContentWarning.NSFW

    source {
        lang = "pl"
        baseUrl = "https://boli-blog.pl"
    }
}
