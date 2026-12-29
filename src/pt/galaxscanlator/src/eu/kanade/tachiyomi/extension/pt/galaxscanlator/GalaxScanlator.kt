package eu.kanade.tachiyomi.extension.pt.galaxscanlator

import android.content.SharedPreferences
import androidx.preference.EditTextPreference
import androidx.preference.PreferenceScreen
import eu.kanade.tachiyomi.multisrc.zeistmanga.ZeistManga
import eu.kanade.tachiyomi.source.ConfigurableSource
import keiyoushi.annotation.Source
import keiyoushi.network.rateLimit
import keiyoushi.source.model.Page
import keiyoushi.source.model.SManga
import keiyoushi.utils.aesGcm
import keiyoushi.utils.asJsoup
import keiyoushi.utils.getPreferencesLazy
import keiyoushi.utils.parseAs
import okhttp3.OkHttpClient
import org.jsoup.nodes.Document
import javax.crypto.AEADBadTagException
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import kotlin.io.encoding.Base64
import kotlin.time.Duration.Companion.seconds

@Source
abstract class GalaxScanlator :
    ZeistManga(),
    ConfigurableSource {
    override fun OkHttpClient.Builder.configureClient() = rateLimit(5, 2.seconds)

    override val popularMangaSelector = "#PopularPosts2 article"
    override val popularMangaSelectorTitle = "h4"
    override val popularMangaSelectorUrl = "a"

    // The cover grid and the post body holding #synopsis and #extra-info are siblings inside #Blog1
    override val mangaDetailsSelector = "#Blog1"
    override val mangaDetailsSelectorThumbnail = "img[itemprop=image]"
    override val mangaDetailsSelectorGenres = "dt:contains(Gênero) + dd a[rel=tag]"
    override val mangaDetailsSelectorInfo = "#append-info > div, #extra-info > dl"
    override val mangaDetailsSelectorInfoTitle = "dt"
    override val mangaDetailsSelectorInfoDescription = "dd"
    override val mangaDetailsSelectorAltName = "#extra-info dt:contains(Título Alternativo) + dd"

    override fun mangaDetailsParse(document: Document): SManga = super.mangaDetailsParse(document).apply {
        rating = SManga.Rating.of(document.selectFirst("[itemprop=ratingValue]")?.text()?.toDoubleOrNull(), max = 10)
        contentRating = if (document.selectFirst("p:contains(Aviso de Conteúdo Adulto)") != null) SManga.ContentRating.Adults else null
        extraInfo = listOf("Formato", "Serialização", "Publicação").map {
            SManga.ExtraInfo(it, document.selectFirst("#extra-info dt:contains($it) + dd")?.text())
        }
    }

    override val useNewChapterFeed = true
    override val chapterCategory = "Chapter"

    // Like the site's reader: plain chapters list <img> tags, newer ones are encrypted, novels are Drive files or text
    override fun pageListParse(document: Document): List<Page> {
        val raw = document.selectFirst("#zeist-raw-data")!!.text()
        if ("drive.google.com" in raw) return emptyList()
        val images = raw.asJsoup(baseUrl).select("img[src]")
        if (images.isNotEmpty()) return images.mapIndexed { i, img -> Page(i, imageUrl = img.attr("abs:src").toOriginalSize()) }
        val encrypted = raw.replace(WHITESPACE_REGEX, "")
        if (!BASE64_REGEX.matches(encrypted)) return emptyList()
        return decrypt(encrypted).mapIndexed { i, url -> Page(i, imageUrl = url.toOriginalSize()) }
    }

    // base64(salt[16] | iv[12] | AES-256-GCM ciphertext), keyed by PBKDF2 over a password the site hands out on Discord
    private fun decrypt(encrypted: String): List<String> {
        val data = Base64.Mime.withPadding(Base64.PaddingOption.PRESENT_OPTIONAL).decode(encrypted)
        val salt = data.copyOfRange(0, 16)
        val iv = data.copyOfRange(16, 28)
        val ciphertext = data.copyOfRange(28, data.size)
        val extra = preferences.getString(PREF_PASSWORDS, "")!!.split(",").map(String::trim).filter(String::isNotEmpty)
        for (password in (extra + PASSWORDS).distinct()) {
            val key = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                .generateSecret(PBEKeySpec(password.toCharArray(), salt, 100_000, 256))
                .encoded
            val plain = try {
                aesGcm(key, iv).doFinal(ciphertext)
            } catch (_: AEADBadTagException) {
                continue
            }
            return plain.decodeToString().parseAs()
        }
        throw Exception("Capítulo protegido por senha: adicione a senha do Discord do site nas configurações da extensão")
    }

    private val preferences: SharedPreferences by getPreferencesLazy()

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        EditTextPreference(screen.context).apply {
            key = PREF_PASSWORDS
            title = "Senhas do leitor"
            summary = "Senhas extras para capítulos protegidos, separadas por vírgula. Encontre-as no Discord do site."
            dialogTitle = title
        }.let(screen::addPreference)
    }

    override val hasFilters = true
    override val hasLanguageFilter = false

    companion object {
        private const val PREF_PASSWORDS = "pref_reader_passwords"
        private val PASSWORDS = listOf("728243", "7354744", "56837", "101419")
        private val WHITESPACE_REGEX = Regex("""\s""")
        private val BASE64_REGEX = Regex("""[A-Za-z0-9+/]+={0,2}""")
    }
}
