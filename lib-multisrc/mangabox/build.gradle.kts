plugins {
    alias(kei.plugins.multisrc)
}

dependencies {
    implementation(project(":lib:imagesize"))
}

keiyoushi {
    baseVersionCode = 22
    libVersion = "1.6"
}
