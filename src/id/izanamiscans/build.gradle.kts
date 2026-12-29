import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Asmori"
    versionCode = 5
    contentWarning = ContentWarning.MIXED

    source {
        lang = "id"
        baseUrl = "https://asmori.my.id"
        // Kept from "Izanami Scans"
        id = 831567442922111170L
    }

    deeplink {
        path("/komik/..*")
        path("/baca/..*")
    }
}
