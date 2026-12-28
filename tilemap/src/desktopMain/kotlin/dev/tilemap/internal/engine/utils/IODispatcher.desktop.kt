// MapComposeMP 1.1.7, Pierre Laurence and contributors, Apache-2.0.
// Modified by TileMap: private namespace and internal visibility. See ENGINE.md.
package dev.tilemap.internal.engine.utils

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers

internal actual val IODispatcher: CoroutineDispatcher = Dispatchers.IO
