package br.com.treino.importexport.migration

import br.com.treino.importexport.schema.*
import kotlinx.serialization.json.*

/** Dispatch by external schema version, independently of Room's database version. */
object ImportMigrations {
    fun toCurrent(root: JsonObject): JsonObject {
        val version = (root["schema_version"] as? JsonPrimitive)?.takeUnless { it.isString }?.intOrNull
            ?: throw ImportValidationException(ImportIssue.INVALID_CONTENT, "schema_version")
        if ((root["type"] as? JsonPrimitive)?.content != "program") {
            throw ImportValidationException(ImportIssue.WRONG_FORMAT, "type")
        }
        return when (version) {
            1 -> root
            // Future migrations form an explicit v1 -> v2 -> current chain here.
            else -> throw ImportValidationException(ImportIssue.UNSUPPORTED_VERSION, "schema_version")
        }
    }
}
