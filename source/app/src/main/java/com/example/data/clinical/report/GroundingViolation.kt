package com.example.data.clinical.report

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.buildClassSerialDescriptor
import kotlinx.serialization.descriptors.element
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonEncoder
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

@Serializable
enum class GroundingViolationCode {
    MEASUREMENT_MISMATCH,
    CONTEXT_MISMATCH,
    CLASSIFICATION_MISMATCH,
    GUIDANCE_MISMATCH,
    SOURCE_MISMATCH,
    CAUTION_MISMATCH,
    NUMERIC_CLAIM_MISMATCH,
    UNREGISTERED_BODY_NUMBER,
    DOMAIN_MIXING,
    FORBIDDEN_DIAGNOSTIC_EXPRESSION,
    DOSE_GENERATION,
    UNVERIFIABLE_CLAIM
}

@Serializable(with = GroundingViolationValueSerializer::class)
data class GroundingViolationValue(
    val present: Boolean,
    val value: JsonElement?
) {
    init {
        require(present == (value != null)) {
            "A present violation value requires a JSON value; an absent value has no counterpart."
        }
    }

    companion object {
        fun present(value: JsonElement): GroundingViolationValue = GroundingViolationValue(true, value)

        fun absent(): GroundingViolationValue = GroundingViolationValue(false, null)

        internal fun fromNullable(value: JsonElement?): GroundingViolationValue =
            value?.let(::present) ?: absent()
    }
}

object GroundingViolationValueSerializer : KSerializer<GroundingViolationValue> {
    override val descriptor: SerialDescriptor = buildClassSerialDescriptor("GroundingViolationValue") {
        element<Boolean>("present")
        element<JsonElement>("value")
    }

    override fun serialize(encoder: Encoder, value: GroundingViolationValue) {
        val jsonEncoder = encoder as? JsonEncoder
            ?: throw SerializationException("GroundingViolationValue supports JSON serialization only.")
        jsonEncoder.encodeJsonElement(
            buildJsonObject {
                put("present", value.present)
                put("value", value.value ?: JsonNull)
            }
        )
    }

    override fun deserialize(decoder: Decoder): GroundingViolationValue {
        val jsonDecoder = decoder as? JsonDecoder
            ?: throw SerializationException("GroundingViolationValue supports JSON serialization only.")
        val valueObject = jsonDecoder.decodeJsonElement() as? kotlinx.serialization.json.JsonObject
            ?: throw SerializationException("GroundingViolationValue must be a JSON object.")
        val presentPrimitive = valueObject["present"] as? JsonPrimitive
            ?: throw SerializationException("GroundingViolationValue requires a boolean present field.")
        if (presentPrimitive.isString) {
            throw SerializationException("GroundingViolationValue present must be a JSON boolean.")
        }
        val present = presentPrimitive.content.toBooleanStrictOrNull()
            ?: throw SerializationException("GroundingViolationValue requires a boolean present field.")
        val jsonValue = valueObject["value"]
            ?: throw SerializationException("GroundingViolationValue requires a value field.")
        if (!present && jsonValue != JsonNull) {
            throw SerializationException("An absent violation value must encode value as JSON null.")
        }
        return if (present) {
            GroundingViolationValue.present(jsonValue)
        } else {
            GroundingViolationValue.absent()
        }
    }
}

@Serializable
data class GroundingViolation(
    val code: GroundingViolationCode,
    val field: String,
    val aiValue: GroundingViolationValue,
    val approvedValue: GroundingViolationValue,
    val message: String
)
