@file:OptIn(dev.tilemap.internal.session.TileProviderInternal::class)

package dev.tilemap.internal.http

import io.ktor.client.HttpClient

internal expect fun diskClient(config: dev.tilemap.TileDiskCache, revision: String): HttpClient
internal expect suspend fun clearDisk(config: dev.tilemap.TileDiskCache, revision: String)
internal expect fun platformClient(): HttpClient
internal expect fun validHttpsTemplate(expanded: String): Boolean
internal expect fun httpDateDelay(value: String): Long?
internal expect fun transportFailure(error: Exception): dev.tilemap.internal.session.TileFailure
