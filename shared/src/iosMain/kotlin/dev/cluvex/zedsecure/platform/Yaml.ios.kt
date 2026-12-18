package dev.cluvex.zedsecure.platform

import it.krzeminski.snakeyaml.engine.kmp.api.Load
import it.krzeminski.snakeyaml.engine.kmp.api.LoadSettings
import it.krzeminski.snakeyaml.engine.kmp.schema.FailsafeSchema

internal actual fun parseYaml(text: String): Any? {
    val settings = LoadSettings(
        schema = FailsafeSchema(),
        allowDuplicateKeys = true,
        maxAliasesForCollections = 100,
        codePointLimit = 32 * 1024 * 1024,
    )
    return Load(settings).loadOne(text)
}
