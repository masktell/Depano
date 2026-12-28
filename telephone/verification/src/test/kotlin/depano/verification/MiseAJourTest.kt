package depano.verification

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer

class MiseAJourTest {
    private val fichier = "https://github.com/masktell/Depano/releases/download/v0.3.0/Depano-S.apk"

    private fun publication(numero: String = "v0.3.0", adresse: String = fichier.replace("v0.3.0", numero)) =
        """{"tag_name":"$numero","assets":[{"name":"Depano-C.exe","browser_download_url":"https://github.com/masktell/Depano/releases/download/v0.3.0/Depano-C.exe"},{"name":"Depano-S.apk","browser_download_url":"$adresse"}]}"""

    @Test
    fun version_plus_recente() {
        assertEquals(MiseAJour("0.3.0", fichier), lireMiseAJour(publication(), "0.2.0"))
        assertNotNull(lireMiseAJour(publication("v0.10.0"), "0.9.0"))
    }

    @Test
    fun rien_a_proposer() {
        for (numero in listOf("v0.2.0", "v0.1.9", "v0.10", "nouvelle", "")) assertNull(lireMiseAJour(publication(numero), "0.2.0"), numero)
        assertNull(lireMiseAJour(publication(adresse = fichier.replace(".apk", ".zip")), "0.2.0"))
    }

    @Test
    fun adresse_etrangere_refusee() {
        for (adresse in listOf(
            "https://exemple.fr/Depano-S.apk",
            "http://github.com/masktell/Depano/releases/download/v0.3.0/Depano-S.apk",
            "https://github.com/autre/Depano/releases/download/v0.3.0/Depano-S.apk",
            "https://github.com/masktell/Depano/releases/download/../../../../autre/x.apk",
            "fichier",
        )) assertNull(lireMiseAJour(publication(adresse = adresse), "0.2.0"), adresse)
    }

    @Test
    fun reponse_illisible() {
        for (reponse in listOf("", "[]", "{}", """{"tag_name":3,"assets":[]}""", """{"tag_name":"v0.3.0","assets":[1]}""", """{"tag_name":"v0.3.0"}"""))
            assertNull(lireMiseAJour(reponse, "0.2.0"), reponse)
    }

    @Test
    fun demande_la_derniere_version() = runBlocking {
        MockWebServer().use { site ->
            site.start()
            site.enqueue(MockResponse(body = publication()))
            site.enqueue(MockResponse(code = 404))
            val adresse = site.url("/derniere").toString()
            assertEquals("0.3.0", chercherMiseAJour("0.2.0", adresse = adresse)?.numero)
            assertEquals("Depano", site.takeRequest().headers["User-Agent"])
            assertNull(chercherMiseAJour("0.2.0", adresse = adresse))
        }
        assertNull(chercherMiseAJour("0.2.0", adresse = "http://127.0.0.1:1/"))
    }
}
