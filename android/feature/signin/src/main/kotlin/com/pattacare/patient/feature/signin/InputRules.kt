package com.pattacare.patient.feature.signin

/**
 * What patients may type. These match the backend's own rules, so the app never sends something
 * the backend would refuse for its shape.
 */
object InputRules {
    const val CODE_LENGTH = 8
    const val PASSWORD_MIN = 8
    const val PASSWORD_MAX = 128
    private const val NUMBER_MAX = 40

    /** The backend's code alphabet: no 0, O, 1, I or L, which look alike. */
    private const val CODE_ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789"

    /**
     * Hospital numbers: letters, digits, dashes and underscores, kept exactly as typed. Capital and
     * small letters are not changed, because the hospital may have two numbers that differ only in
     * them (for example "abc123456" and "ABC123456").
     */
    fun cleanHospitalNumber(typed: String): String = typed
        .filter { it in 'A'..'Z' || it in 'a'..'z' || it in '0'..'9' || it == '-' || it == '_' }
        .take(NUMBER_MAX)

    fun hospitalNumberLooksRight(number: String): Boolean = number.isNotEmpty() && number.first().isLetterOrDigit()

    /**
     * Codes: lower case, spaces and dashes are fine, as when pasted from a message. Look-alike
     * characters are read as the ones the code can contain (O as 0 is not allowed, so it is dropped).
     */
    fun cleanCode(typed: String): String = typed
        .uppercase()
        .filter { it in CODE_ALPHABET }
        .take(CODE_LENGTH)

    /** A code inside a longer text, written as `K7QM-3HXP`, `K7QM 3HXP` or `K7QM3HXP`. */
    private val CODE_IN_TEXT = Regex("(?<![A-Z0-9])([$CODE_ALPHABET]{4})[ -]?([$CODE_ALPHABET]{4})(?![A-Z0-9])")

    /**
     * For the "Paste code" button: patients often copy the whole message, such as
     * "Your Pattacare code is K7QM-3HXP". This finds the code in it. Without one, the text is
     * cleaned as if typed.
     */
    fun codeFromPasted(text: String): String {
        val match = CODE_IN_TEXT.find(text.uppercase()) ?: return cleanCode(text)
        return match.groupValues[1] + match.groupValues[2]
    }

    fun codeComplete(code: String): Boolean = code.length == CODE_LENGTH

    fun passwordLongEnough(password: String): Boolean = password.length >= PASSWORD_MIN && password.isNotBlank()
}
