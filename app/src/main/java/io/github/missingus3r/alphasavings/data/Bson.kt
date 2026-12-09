package io.github.missingus3r.alphasavings.data

import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.JsonTransformingSerializer
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonObject
import org.bson.Document
import org.bson.types.ObjectId

/** Ida y vuelta entre documentos de Mongo y JSON, sin Android (se prueba en la PC). */
object Bson {
    /**
     * Documento de Mongo a JSON a mano: un número entero puede venir como Int32, Int64 o Double
     * (si lo escribió otro programa, p. ej. Node), y kotlinx no lee "1.7E12" como Long.
     */
    fun toJson(v: Any?): JsonElement = when (v) {
        null -> JsonNull
        is Map<*, *> -> JsonObject(v.entries.associate { (k, x) -> k.toString() to toJson(x) })
        is List<*> -> JsonArray(v.map { toJson(it) })
        is String -> JsonPrimitive(v)
        is Boolean -> JsonPrimitive(v)
        is Int, is Long -> JsonPrimitive((v as Number).toLong())
        is Number -> v.toDouble().let { d ->
            if (d == Math.rint(d) && kotlin.math.abs(d) < 9e15) JsonPrimitive(d.toLong()) else JsonPrimitive(d)
        }
        is java.util.Date -> JsonPrimitive(v.time)
        is ObjectId -> JsonPrimitive(v.toHexString())
        else -> JsonPrimitive(v.toString())
    }

    /**
     * JSON a documento de Mongo como lo escribe el escritorio: los enteros como Int64 (tiempos, meses) y
     * los números con decimales como Double (kotlinx escribe un Double siempre con punto: `100.0`).
     */
    fun toDocument(o: JsonObject): Document = Document().apply { o.forEach { (k, v) -> put(k, value(v)) } }

    private fun value(e: JsonElement): Any? = when (e) {
        JsonNull -> null
        is JsonObject -> toDocument(e)
        is JsonArray -> e.map { value(it) }
        is JsonPrimitive -> when {
            e.isString -> e.content
            e.booleanOrNull != null -> e.booleanOrNull
            e.content.any { it == '.' || it == 'e' || it == 'E' } -> e.content.toDouble()
            else -> e.content.toLongOrNull() ?: e.content.toDouble()
        }
    }

    /**
     * Para los modelos con `extra`: al leer, los campos que el modelo no conoce van a `extra`; al escribir,
     * vuelven arriba (sin pisar a los conocidos). Así lo que agregue el escritorio no se pierde al pasar
     * por el teléfono.
     */
    fun <T> keepExtra(ser: KSerializer<T>): KSerializer<T> = object : JsonTransformingSerializer<T>(ser) {
        private val known = (0 until ser.descriptor.elementsCount).map { ser.descriptor.getElementName(it) }.toSet() - EXTRA

        override fun transformDeserialize(element: JsonElement): JsonElement {
            val o = element.jsonObject
            val extra = o.filterKeys { it !in known }
            return JsonObject(o.filterKeys { it in known } + (EXTRA to JsonObject(extra)))
        }

        override fun transformSerialize(element: JsonElement): JsonElement {
            val o = element.jsonObject
            val extra = (o[EXTRA] as? JsonObject).orEmpty().filterKeys { it !in known && it != "_id" }
            return JsonObject(extra + o.filterKeys { it != EXTRA })
        }
    }

    private const val EXTRA = "extra"
}
