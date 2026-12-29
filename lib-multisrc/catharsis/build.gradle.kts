plugins {
    alias(kei.plugins.multisrc)
}

keiyoushi {
    baseVersionCode = 4
}

dependencies {
    api(project(":lib:cronet"))
    api(project(":lib:webviewpatch"))
}
