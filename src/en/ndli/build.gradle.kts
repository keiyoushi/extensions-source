import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "NDLI"
    versionCode = 0
    contentWarning = ContentWarning.SAFE

    source {
        lang = "en"
        baseUrl = "https://ndl.iitkgp.ac.in"
    }

    deeplink {
        path("/[a-z]{2}_document/..*")
    }
}

dependencies {
    testImplementation(libs.junit)
}

// The @Source processor only applies to the main source set.
tasks.matching { it.name.startsWith("ksp") && it.name.contains("UnitTest") }.configureEach {
    enabled = false
}
