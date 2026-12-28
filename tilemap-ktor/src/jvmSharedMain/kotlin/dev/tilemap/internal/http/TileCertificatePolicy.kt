/*
 * Copyright (c) 2026 OkHttp Authors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package dev.tilemap.internal.http

import okhttp3.CertificatePinner
import okhttp3.Interceptor
import okhttp3.Response
import javax.net.ssl.SSLPeerUnverifiedException

// Adapted from OkHttp 5.5.1 CertificateBlocklist.kt (CVE-2026-111943).
// Same SHA-256 SPKI digests, in CertificatePinner's public pin format. Android
// compileSdk 36 cannot consume the 5.5.1 AAR. Keep this check even when an app
// supplies its own compatible OkHttp version. Remove once both targets require 5.5.1+.
internal val blockedTileKeys = setOf(
    "sha256/Q7/6GdbvZRRR9oQeAZkx6W9vLq7/KKtLbxzkV23icXs=",
    "sha256/Sd01PcK5GaN3BkURfQ5gwWEV59G8JZ7v5zSwDqQ0/l8=",
    "sha256/XAZgorFkkQ2P9YnBjhRVLp4Owjfc7+LLc21BpIEfgaA=",
    "sha256/Y+zv7kMdSVI7wRNsTnLQIGpHcIbK9gbNXPAlaGwQnPg=",
    "sha256/ksBj1n6PFNtx0ojhEmb/2vacvxFfe6sU87wvaNJeDjA=",
    "sha256/4CVMf83CZeLw+KQo2rt1q0rgObSHLWL17lfwh31aikE=",
    "sha256/6+1kdcLC2A/LGZ8/6N1uazzmC3frFdTkLD3sDG9bUQU=",
    "sha256/7E/6GtCsiAgTFLeq/+9qkfl81XKRu1umhsVBX1609rY=",
)

/** Additional rejection only. OkHttp owns TLS trust and hostname verification. */
internal class TileCertificatePolicy(
    private val blocked: Set<String> = blockedTileKeys
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        // Network interceptors run after TLS validation, before any HTTP headers
        // or URL are sent. Check the actual connection, including pooled sockets.
        val peers = chain.connection()?.handshake()?.peerCertificates
        if (peers.isNullOrEmpty() || peers.any { CertificatePinner.pin(it) in blocked }) {
            throw SSLPeerUnverifiedException("Tile server certificate rejected")
        }
        return chain.proceed(chain.request())
    }
}
