package app.ocmobile.ui

enum class EnterKeyMode { Physical, Always, Never }

fun enterShouldSend(mode: EnterKeyMode, hasPhysicalKeyboard: Boolean, shiftPressed: Boolean): Boolean =
    !shiftPressed && when (mode) {
        EnterKeyMode.Always -> true
        EnterKeyMode.Physical -> hasPhysicalKeyboard
        EnterKeyMode.Never -> false
    }

fun enterKeyModeFromPref(value: String?): EnterKeyMode = when (value) {
    "always" -> EnterKeyMode.Always
    "never" -> EnterKeyMode.Never
    else -> EnterKeyMode.Physical
}

fun EnterKeyMode.prefValue(): String = when (this) {
    EnterKeyMode.Physical -> "physical"
    EnterKeyMode.Always -> "always"
    EnterKeyMode.Never -> "never"
}
