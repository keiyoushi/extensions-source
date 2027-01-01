import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "GetComics"
    versionCode = 0
    contentWarning = ContentWarning.MIXED

    source {
        lang = "en"
        baseUrl = "https://getcomics.org"
    }

    deeplink {
        path("/dc/..*")
        path("/marvel/..*")
        path("/other-comics/..*")
        path("/tag/..*")
    }
}

dependencies {
    implementation(project(":lib:rar"))
    implementation("com.github.gpanther:java-nat-sort:natural-comparator-1.1")
}
