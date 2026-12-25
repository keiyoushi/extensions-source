plugins {
    alias(kei.plugins.multisrc)
}

keiyoushi {
    baseVersionCode = 1
}

dependencies {
    api(project(":lib:i18n"))
}
