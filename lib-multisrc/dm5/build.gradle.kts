plugins {
    alias(kei.plugins.multisrc)
}

keiyoushi {
    baseVersionCode = 2
}

dependencies {
    api(project(":lib:unpacker"))
}
