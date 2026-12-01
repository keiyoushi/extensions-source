package keiyoushi.processor

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File
import java.net.URLClassLoader

class ModelProcessorTest {
    private fun dirs(set: String) = System.getProperty(set).split(File.pathSeparator).map(::File)

    // Probe.run() with core and the probe on [app]'s classes.
    private fun probe(app: String): List<String> {
        val urls = (dirs("previewProbe") + dirs("previewCore") + dirs(app)).map { it.toURI().toURL() }
        URLClassLoader(urls.toTypedArray(), javaClass.classLoader).use { loader ->
            val probe = loader.loadClass("probe.Probe")
            @Suppress("UNCHECKED_CAST")
            return probe.getMethod("run").invoke(probe.getField("INSTANCE").get(null)) as List<String>
        }
    }

    @Test
    fun `app with the preview members gets the values`() {
        assertEquals(
            listOf(
                "manga t [a, b] Erotic Rating(score=85, votes=3) [ExternalLink(label=Site, url=https://site.test, language=null)]",
                "manga Suggestive",
                "chapter Scheduled(unlockAt=5) https://thumb.test 0.5",
                "chapter Locked",
                "page true",
                "update t true",
                "decode decoded x",
                "source 1 ProbeSourcePreview",
                "resource true https://x",
                "migrations [2]",
                "flags true true true true",
            ),
            probe("previewLib"),
        )
    }

    @Test
    fun `app with older enum and sealed sets falls back instead of throwing`() {
        assertEquals(
            listOf(
                "manga t [a, b] Safe Rating(score=85, votes=3) [ExternalLink(label=Site, url=https://site.test, language=null)]",
                "manga Suggestive",
                "chapter Open https://thumb.test 0.5",
                "chapter Locked",
                "page true",
                "update t true",
                "decode decoded x",
                "source 1 ProbeSourcePreview",
                "resource true https://x",
                "migrations [2]",
                "flags true true false true",
            ),
            probe("previewOlder"),
        )
    }

    @Test
    fun `stock app gets the absent values and loads the source`() {
        assertEquals(
            listOf(
                "manga t [] Safe null []",
                "manga Safe",
                "chapter Open null null",
                "chapter Open",
                "page false",
                "update t false",
                "decode The app has no ImageDecoder.decode",
                "source 1 ProbeSource",
                "flags false false false false",
            ),
            probe("previewStock"),
        )
    }
}
