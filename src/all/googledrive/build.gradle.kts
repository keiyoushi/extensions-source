import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Google Drive"
    versionCode = 0
    contentWarning = ContentWarning.MIXED

    source {
        lang = "all"
        baseUrl = "https://drive.google.com"
    }

    deeplink {
        path("/drive/folders/..*")
        path("/drive/u/.*/folders/..*")
    }
}

dependencies {
    implementation("com.github.gpanther:java-nat-sort:natural-comparator-1.1")
}
