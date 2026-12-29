package com.audmist.core

import kotlinx.serialization.json.JsonObject

/** Turns a project of one version into the next one. */
internal typealias Upgrade = (JsonObject) -> JsonObject

/**
 * Brings an older project up to [target], one version at a time, so each step is
 * written once and never touched again. A project that is already there, or
 * newer, is returned as it is.
 */
internal fun JsonObject.upgraded(from: Int, target: Int, steps: Map<Int, Upgrade>): JsonObject {
    var result = this
    for (version in from until target) {
        val step = checkNotNull(steps[version]) { "No upgrade from version $version" }
        result = step(result)
    }
    return result
}
