package com.twohandslifted.dnslock

/**
 * Recognises the system screens from which DNS Lock itself could be force-stopped, uninstalled
 * or switched off. Matching is on the window's visible text, in English.
 */
object ProtectedScreenMatcher {

    private const val SETTINGS_PACKAGE = "com.android.settings"
    private val INSTALLER_PACKAGES = setOf(
        "com.android.packageinstaller",
        "com.google.android.packageinstaller",
        "com.samsung.android.packageinstaller"
    )

    /** Every package whose windows are worth checking. */
    val PACKAGES: Set<String> = INSTALLER_PACKAGES + SETTINGS_PACKAGE

    fun isProtectedScreen(
        packageName: String,
        texts: List<CharSequence>,
        appLabel: String,
        serviceDescription: String
    ): Boolean {
        val trimmed = texts.map { it.toString().trim() }
        // Exact match, so an app merely containing our name ("DNS Locker") is left alone.
        val namesUs = appLabel in trimmed
        fun hasButton(label: String) = trimmed.any { it.equals(label, ignoreCase = true) }

        return when (packageName) {
            SETTINGS_PACKAGE ->
                // App Info, matched on its buttons rather than any mention of uninstalling...
                (namesUs && (hasButton("Force stop") || hasButton("Uninstall"))) ||
                    // ...or our own page under Accessibility, the only screen with our description.
                    trimmed.any { it.contains(serviceDescription) }

            // "uninstall" wording only, so Android's update prompt for us stays usable.
            in INSTALLER_PACKAGES ->
                namesUs && trimmed.any { it.contains("uninstall", ignoreCase = true) }

            else -> false
        }
    }
}
