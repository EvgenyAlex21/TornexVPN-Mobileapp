package app.tornex.vpn

/** Matches optional V2RayTun-style network tags while leaving untagged profiles visible. */
internal fun matchesCurrentNetworkProfile(profileName: String, currentNetworkType: String): Boolean {
    val tags = Regex("(?i)(?:^|[^A-Z0-9])(LTE|MOBILE|WIFI)(?:$|[^A-Z0-9])")
        .findAll(profileName).map { it.groupValues[1].uppercase() }.toSet()
    if (tags.isEmpty() || currentNetworkType !in setOf("wifi", "mobile")) return true
    return when (currentNetworkType) {
        "wifi" -> "WIFI" in tags
        "mobile" -> "LTE" in tags || "MOBILE" in tags
        else -> true
    }
}
