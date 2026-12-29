import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Twatt"
    versionCode = 3
    contentWarning = ContentWarning.MIXED

    source {
        lang = "fr"
        baseUrl = "https://twatt.fr"
    }

    deeplink {
        path("/serie/..*")
        path("/chapitre/..*")
    }
}

dependencies {
    implementation(project(":lib:dataimage"))
}
