plugins {
    alias(kei.plugins.multisrc)
}

keiyoushi {
    baseVersionCode = 3
}

dependencies {
    api(project(":lib:cronet"))
    api(project(":lib:webviewpatch"))
}
