plugins {
    alias(kei.plugins.multisrc)
}

keiyoushi {
    baseVersionCode = 3
    libVersion = "1.6"
}

dependencies {
    api(project(":lib:cronet"))
    api(project(":lib:webviewpatch"))
}
