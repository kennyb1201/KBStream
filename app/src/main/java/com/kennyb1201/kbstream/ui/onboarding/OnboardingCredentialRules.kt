package com.kennyb1201.kbstream.ui.onboarding

/** Pure credential-form checks shared by TV and phone onboarding/auth forms. */
object OnboardingCredentialRules {
    private val EMAIL = Regex("^[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$")

    fun isValidEmail(email: String): Boolean = EMAIL.matches(email.trim())

    /** Six non-space characters minimum: six spaces is not a password. */
    fun isValidPassword(password: String): Boolean =
        password.length >= 6 && password.any { !it.isWhitespace() }

    fun passwordsMatch(password: String, confirm: String): Boolean =
        password.isNotEmpty() && password == confirm

    fun canSignIn(email: String, password: String): Boolean =
        isValidEmail(email) && isValidPassword(password)

    fun canCreate(email: String, password: String, confirm: String): Boolean =
        canSignIn(email, password) && passwordsMatch(password, confirm)
}
