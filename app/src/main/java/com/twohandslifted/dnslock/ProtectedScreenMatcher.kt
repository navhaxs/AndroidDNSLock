package com.twohandslifted.dnslock

/**
 * Recognises the system screens from which DNS Lock itself could be force-stopped, uninstalled
 * or switched off. Matching is on the window's visible text, in English.
 */
object ProtectedScreenMatcher {

    private const val SETTINGS_PACKAGE = "com.android.settings"

    /** Settings buttons that, next to our name, can stop, remove or reset the app. */
    private val DANGEROUS_BUTTONS = listOf("Force stop", "Uninstall", "Clear data", "Clear storage")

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
        fun hasText(expected: String) = trimmed.any { it.equals(expected, ignoreCase = true) }

        return when (packageName) {
            SETTINGS_PACKAGE ->
                // App Info and Storage, matched on buttons rather than any mention of uninstalling...
                (namesUs && DANGEROUS_BUTTONS.any(::hasText)) ||
                    // ...or our own page under Accessibility: its shortcut row, and its
                    // description footer, which is not always in the tree.
                    hasText("$appLabel shortcut") ||
                    trimmed.any { it.contains(serviceDescription) }

            // "uninstall" wording only, so Android's update prompt for us stays usable.
            in INSTALLER_PACKAGES ->
                namesUs && trimmed.any { it.contains("uninstall", ignoreCase = true) }

            else -> false
        }
    }
}
