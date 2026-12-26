package io.github.ctorres345.hemisphere.core.domain.files

import java.text.Normalizer

/**
 * What the user typed to find a name: it [matches] a name that has it anywhere. Case and accents make no difference
 * (`cancion` finds `Canción.mp3`), nor do spaces around it.
 */
data class NameQuery(
    val text: String,
) {
    private val wanted = text.trim().folded()

    /** Nothing was typed, so there is nothing to look for. */
    val isBlank: Boolean get() = wanted.isEmpty()

    /** Whether [other] finds the same names. */
    fun findsAs(other: NameQuery): Boolean = wanted == other.wanted

    fun matches(name: String): Boolean = !isBlank && wanted in name.folded()
}

/**
 * This text without accents and in one case. Upper case first, as some small letters share a capital (`σ` and `ς`).
 * Only the accents of Latin, Greek and Cyrillic letters go: the marks of other scripts change the letter.
 */
private fun String.folded(): String {
    val decomposed = if (all { it < FIRST_NON_ASCII }) this else Normalizer.normalize(this, Normalizer.Form.NFD)
    return buildString(decomposed.length) {
        decomposed.forEach { if (it !in ACCENTS) append(it.uppercaseChar().lowercaseChar()) }
    }
}

private const val FIRST_NON_ASCII = '\u0080'
private val ACCENTS = '\u0300'..'\u036F'
