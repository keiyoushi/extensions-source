import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Twi4"
    versionCode = 1
    contentWarning = ContentWarning.SAFE

    source {
        lang = "ja"
        // The domain sai-zen-sen.jp directs to their main site rather than Twi4. It has to be /comics/twi4
        baseUrl = "https://sai-zen-sen.jp/comics/twi4"
    }

    deeplink {
        path("/comics/twi4/..*/.*")
    }
}
