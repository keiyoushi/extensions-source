plugins {
    alias(kei.plugins.multisrc)
}

dependencies {
    implementation(project(":lib:imagesize"))
}

keiyoushi {
    baseVersionCode = 11
    libVersion = "1.6"

    deeplink {
        path("/series/comic/..*")
    }
}
