import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Ariverse"
    versionCode = 57
    contentWarning = ContentWarning.MIXED

    source {
        lang = "vi"
        baseUrl {
            custom("https://arigl.xyz")
        }
        id = 4480433466073326866
    }

    deeplink {
        path("/comic/story/..*")
    }
}
