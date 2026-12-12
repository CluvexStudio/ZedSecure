package dev.cluvex.zedsecure.platform

import org.snakeyaml.engine.v2.api.Load
import org.snakeyaml.engine.v2.api.LoadSettings
import org.snakeyaml.engine.v2.schema.FailsafeSchema

internal actual fun parseYaml(text: String): Any? {
    val settings = LoadSettings.builder()
        .setSchema(FailsafeSchema())
        .setAllowDuplicateKeys(true)
        .setMaxAliasesForCollections(100)
        .setCodePointLimit(32 * 1024 * 1024)
        .build()
    return Load(settings).loadFromString(text)
}
