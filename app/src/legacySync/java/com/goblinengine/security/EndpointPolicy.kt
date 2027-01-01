// Standalone mirror of GoblinEngine alpha.11 EndpointPolicy.
package com.goblinengine.security

import java.net.URI
import java.util.Locale

/**
 * Application-layer HTTP policy. HTTPS is default; cleartext needs explicit approval
 * for one exact origin. Approval is NOT proof that a host is on a trusted LAN.
 * Never use this as a substitute for platform TLS or SMB security.
 */
object EndpointPolicy {
    data class Origin internal constructor(val scheme: String, val host: String, val port: Int)

    fun origin(url: String): Origin? {
        val uri = try { URI(url) } catch (_: IllegalArgumentException) { return null }
            catch (_: java.net.URISyntaxException) { return null }
        val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return null
        if (scheme != "https" && scheme != "http") return null
        if (uri.isOpaque || uri.rawUserInfo != null || uri.rawFragment != null) return null
        val host = uri.host?.lowercase(Locale.ROOT) ?: return null
        if (host.isBlank() || '%' in host || uri.rawAuthority?.endsWith(":") == true) return null
        val port = if (uri.port == -1) (if (scheme == "https") 443 else 80) else uri.port
        if (port !in 1..65535) return null
        return Origin(scheme, host, port)
    }

    /** Create only after the user explicitly accepts the cleartext warning for this endpoint. */
    fun approvedCleartextOrigin(url: String): Origin? = origin(url)?.takeIf { it.scheme == "http" }

    fun allows(url: String, approvedCleartext: Origin? = null): Boolean {
        val target = origin(url) ?: return false
        return target.scheme == "https" || target == approvedCleartext
    }

    /**
     * For credential-bearing clients: disable automatic redirects; resolve Location against
     * the previous URL and check each hop here. Cross-origin redirects and downgrades fail.
     */
    fun allowsRedirect(from: String, to: String, approvedCleartext: Origin? = null): Boolean {
        val source = origin(from) ?: return false
        val target = origin(to) ?: return false
        return source == target && allows(from, approvedCleartext) && allows(to, approvedCleartext)
    }
}
