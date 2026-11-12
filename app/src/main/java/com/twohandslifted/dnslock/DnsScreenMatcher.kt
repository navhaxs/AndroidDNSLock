package com.twohandslifted.dnslock

object DnsScreenMatcher {

    private const val PIXEL_CLASS_FRAGMENT = "PrivateDnsModeDialogPreference"
    private const val SAMSUNG_CLASS_FRAGMENT = "NetworkingSettingsActivity"
    private const val DNS_TEXT = "Private DNS"

    private val CHROME_SECURE_DNS_ANCHORS = listOf(
        "Use your current service provider",
        "Choose another provider"
    )
    private val FIREFOX_DOH_ANCHORS = listOf(
        "Default Protection",
        "Increased Protection",
        "Max Protection"
    )

    fun isDnsScreen(className: String?, textList: List<CharSequence>): Boolean {
        // Stock Android / Pixel: class name alone is sufficient
        if (className != null && className.contains(PIXEL_CLASS_FRAGMENT)) return true
        // Samsung: broad class needs text guard to avoid false-positives
        if (className != null && className.contains(SAMSUNG_CLASS_FRAGMENT)) {
            return textList.any { it.contains(DNS_TEXT) }
        }
        // Fallback: unknown OEM, text-only match
        // Safe because service is scoped to com.android.settings only
        if (textList.any { it.contains(DNS_TEXT) }) return true
        return false
    }

    fun isChromeSecureDnsScreen(texts: List<CharSequence>): Boolean =
        CHROME_SECURE_DNS_ANCHORS.any { anchor -> texts.any { it.contains(anchor) } }

    fun isFirefoxDohScreen(texts: List<CharSequence>): Boolean =
        FIREFOX_DOH_ANCHORS.any { anchor -> texts.any { it.contains(anchor) } }
}
