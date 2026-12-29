package org.dsqrwym.localload.format

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import org.dsqrwym.localload.viewmodel.HeaderRow

sealed interface JsonBodyValidation {
    data object Empty : JsonBodyValidation
    data object Valid : JsonBodyValidation
    data class Invalid(val detail: String) : JsonBodyValidation
}

internal object JsonBodyFormatter {
    private val strictJson = Json {
        isLenient = false
        allowTrailingComma = false
    }
    private val prettyJson = Json {
        isLenient = false
        allowTrailingComma = false
        prettyPrint = true
    }

    fun String.validateJsonBody(): JsonBodyValidation {
        if (isBlank()) return JsonBodyValidation.Empty
        return try {
            val _ = strictJson.parseToJsonElement(this)
            JsonBodyValidation.Valid
        } catch (e: Exception) {
            JsonBodyValidation.Invalid(e.extractJsonErrorDetail())
        }
    }

    fun String.prettyPrintJsonOrNull(): String? {
        if (isBlank()) return null
        return try {
            val element = strictJson.parseToJsonElement(this)
            prettyJson.encodeToString(JsonElement.serializer(), element)
        } catch (_: Exception) {
            null
        }
    }

    fun List<HeaderRow>.expectsJsonBody(): Boolean {
        val contentType = lastOrNull { it.name.trim().equals("content-type", ignoreCase = true) }
            ?.value?.trim()?.lowercase()
            ?: return true
        return contentType.isEmpty() || "json" in contentType
    }

    private fun Throwable.extractJsonErrorDetail(): String {
        val firstLine = message?.lineSequence()?.firstOrNull()?.trim().orEmpty()
        return firstLine.ifEmpty { this::class.simpleName ?: "Syntax error" }
    }
}
