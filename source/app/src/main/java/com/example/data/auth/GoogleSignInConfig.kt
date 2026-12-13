package com.example.data.auth

internal fun resolveGoogleWebClientId(configuredId: String?, projectId: String?): String? {
    val configured = configuredId?.trim()?.takeIf { it.isNotEmpty() && it != "0" }
    if (configured != null) return configured
    // Preserve the existing production fallback without sending development sign-ins to it.
    return if (projectId == "example-firebase-project") {
        "000000000000-placeholder.apps.googleusercontent.com"
    } else null
}
