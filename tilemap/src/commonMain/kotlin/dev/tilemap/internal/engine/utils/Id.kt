@file:OptIn(kotlin.uuid.ExperimentalUuidApi::class)
// MapComposeMP 1.1.7, Pierre Laurence and contributors, Apache-2.0.
// Modified by TileMap: private namespace and internal visibility. See ENGINE.md.
package dev.tilemap.internal.engine.utils

import kotlin.uuid.Uuid

internal fun generateId() = Uuid.random().toString()