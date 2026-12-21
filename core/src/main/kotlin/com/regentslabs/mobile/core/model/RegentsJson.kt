package com.regentslabs.mobile.core.model

import kotlinx.serialization.json.Json

/**
 * Shared immutable kotlinx.serialization Json configurations to avoid per-client and per-request
 * Json instance allocations across `:core` and `:app`.
 *
 * Lives in `core.model` so `core.model`, `core.qr`, and `core.network` maintain a strict DAG.
 */
object RegentsJson {
    val default: Json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        encodeDefaults = true
    }

    val omitNulls: Json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        encodeDefaults = true
        explicitNulls = false
    }

    val pretty: Json = Json {
        ignoreUnknownKeys = true
        prettyPrint = true
        encodeDefaults = true
    }
}
