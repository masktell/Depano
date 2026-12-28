package depano.verification

import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest

class ServeurAidantTest {
    private val cloudflare = MockWebServer()
    private val reponses = mutableMapOf(
        "GET /accounts" to """{"success":true,"result":[{"id":"c1","name":"x"}]}""",
        "GET /accounts/c1/workers/subdomain" to """{"success":true,"result":{"subdomain":"dupont"}}""",
        "GET /accounts/c1/workers/scripts" to """{"success":true,"result":[{"id":"autre"}]}""",
        "PUT /accounts/c1/workers/scripts/depano" to """{"success":true,"result":{}}""",
        "POST /accounts/c1/workers/scripts/depano/subdomain" to """{"success":true,"result":{"enabled":true}}""",
    )
    private val recues = mutableMapOf<String, String>()

    @BeforeTest
    fun demarrer() {
        cloudflare.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val appel = "${request.method} ${request.url.encodedPath}"
                recues[appel] = request.body?.utf8().orEmpty()
                if (request.headers["Authorization"] != "Bearer jeton") return MockResponse(403, body = """{"success":false,"errors":[{"message":"Invalid"}]}""")
                val corps = reponses[appel] ?: return MockResponse(404, body = """{"success":false,"errors":[{"message":"$appel inconnu"}]}""")
                return MockResponse(if ("\"success\":true" in corps) 200 else 400, body = corps)
            }
        }
        cloudflare.start()
    }

    @AfterTest
    fun arreter() = cloudflare.close()

    private fun installer(jeton: String = "jeton") = runBlocking {
        ServeurAidant(cloudflare.url("/").toString().removeSuffix("/")).installer(jeton, "export default {}")
    }

    @Test
    fun adresses() {
        for ((saisie, complete) in listOf(
            "https://depano.dupont.workers.dev" to "https://depano.dupont.workers.dev",
            " https://Depano.Dupont.workers.dev/ " to "https://depano.dupont.workers.dev",
            "wss://aide.exemple.fr/" to "https://aide.exemple.fr",
            "https://exemple.fr:8443/famille/Depano/" to "https://exemple.fr:8443/famille/Depano",
            "depano.dupont.workers.dev" to "https://depano.dupont.workers.dev",
        )) {
            assertEquals(complete, lireAdresse(saisie))
            assertEquals(complete, lireAdresse(complete))
        }
        for (saisie in listOf(
            "", "depano", "a b.dev", "http://depano.dupont.workers.dev", "ws://depano.dev", "moi@depano.dev", "depano..dev",
            "https://exemple.fr/?a=1", "https://exemple.fr/#a", "https://exemple.fr:99999",
        )) assertNull(lireAdresse(saisie), saisie)
    }

    @Test
    fun premiere_installation() {
        assertEquals(Installation.Faite("https://depano.dupont.workers.dev"), installer(" jeton\n"))
        val envoi = recues.getValue("PUT /accounts/c1/workers/scripts/depano")
        for (attendu in listOf(
            "export default {}", "application/javascript+module", """"main_module":"index.js"""", """"new_sqlite_classes":["Seance"]""",
            """"type":"durable_object_namespace"""", """"type":"ratelimit"""", """"new_tag":"v1"""",
        )) assertContains(envoi, attendu)
        assertContains(recues.getValue("POST /accounts/c1/workers/scripts/depano/subdomain"), """"enabled":true""")
    }

    @Test
    fun mise_a_jour_sans_recreer_les_salles() {
        reponses["GET /accounts/c1/workers/scripts"] = """{"success":true,"result":[{"id":"depano","migration_tag":"v1"}]}"""
        assertIs<Installation.Faite>(installer())
        assertTrue("migrations" !in recues.getValue("PUT /accounts/c1/workers/scripts/depano"))
    }

    @Test
    fun compte_sans_adresse() {
        reponses["GET /accounts/c1/workers/subdomain"] = """{"success":false,"errors":[{"code":10007,"message":"absent"}]}"""
        reponses["PUT /accounts/c1/workers/subdomain"] = """{"success":true,"result":{"subdomain":"aide-1234"}}"""
        assertEquals(Installation.Faite("https://depano.aide-1234.workers.dev"), installer())
        assertContains(recues.getValue("PUT /accounts/c1/workers/subdomain"), Regex("""\{"subdomain":"aide-[0-9a-f]{8}"}"""))
    }

    @Test
    fun refus() {
        assertEquals(Installation.JetonRefuse, installer("autre"))
        reponses["GET /accounts"] = """{"success":true,"result":[]}"""
        assertEquals(Installation.JetonRefuse, installer())
        assertEquals(Installation.JetonRefuse, installer("jeton\u00e9"))
    }

    @Test
    fun erreur_de_cloudflare() {
        reponses["PUT /accounts/c1/workers/scripts/depano"] = """{"success":false,"errors":[{"message":"Trop grand"}]}"""
        assertEquals(Installation.Echec("Trop grand"), installer())
    }

    @Test
    fun sans_reseau() {
        cloudflare.close()
        assertEquals(Installation.Injoignable, installer())
    }
}
