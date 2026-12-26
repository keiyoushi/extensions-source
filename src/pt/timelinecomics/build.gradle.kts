import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Timeline Comics"
    versionCode = 2
    contentWarning = ContentWarning.MIXED

    source {
        lang = "pt-BR"
        baseUrl = "https://timelinecomics.blogspot.com"
    }

    deeplink {
        path("/..*/..*/..*.html")
        path("/search/label/..*")
    }
}

dependencies {
    implementation(project(":lib:pdf"))
}
