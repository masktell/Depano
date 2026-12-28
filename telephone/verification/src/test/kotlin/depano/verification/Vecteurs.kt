package depano.verification

import java.io.File
import java.util.Base64
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** Valeurs communes aux tests C# et Kotlin, produites par OpenSSL. */
object Vecteurs {
    val json: JsonObject = Json.parseToJsonElement(File(System.getProperty("vecteurs")).readText()).jsonObject

    fun texte(nom: String): String = json.getValue(nom).jsonPrimitive.content
    fun octets(nom: String): ByteArray = Base64.getDecoder().decode(texte(nom))
}
