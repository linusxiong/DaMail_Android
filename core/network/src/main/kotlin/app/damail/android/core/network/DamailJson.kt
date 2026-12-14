package app.damail.android.core.network

import kotlinx.serialization.json.Json

/**
 * The one Json instance for talking to DaMail.
 * - ignoreUnknownKeys: newer servers add fields.
 * - coerceInputValues: unknown enum values / nulls for non-null fields fall back to defaults.
 * - explicitNulls = false: request bodies omit nulls, which PATCH endpoints read as "unchanged".
 */
val DamailJson: Json =
    Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
        explicitNulls = false
        encodeDefaults = true
    }
