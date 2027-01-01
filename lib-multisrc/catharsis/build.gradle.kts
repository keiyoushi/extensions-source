plugins {
    alias(kei.plugins.multisrc)
}

keiyoushi {
    baseVersionCode = 5
}

dependencies {
    api(project(":lib:cronet"))
    api(project(":lib:webviewpatch"))
}
