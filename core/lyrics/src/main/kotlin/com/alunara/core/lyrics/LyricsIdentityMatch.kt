package com.alunara.core.lyrics

import kotlin.math.abs

/**
 * Shared identity-scoring helpers used by lyrics selection (SimpMusic candidate picking) and
 * document scoring (ArchiveTuneLyricsAdapter) so every provider and the adapter judge identity
 * consistently instead of trusting duration alone.
 */
internal const val LYRICS_IDENTITY_MATCH_BONUS = 150
internal const val LYRICS_IDENTITY_CHECK_LINE_LIMIT = 6
internal const val LYRICS_MIN_IDENTITY_SIMILARITY = 0.5

private const val FUZZY_IDENTITY_SIMILARITY = 0.8
private const val IDENTITY_TOKEN_COVERAGE_THRESHOLD = 0.6
private const val IDENTITY_TERM_MIN_LENGTH = 2
private const val UNAMBIGUOUS_CONTAINMENT_MIN_LENGTH = 4
private const val CJK_IDEOGRAPH_START = 0x2E80
private val WHITESPACE_REGEX = "\\s+".toRegex()
private val NON_WORD_REGEX = "[^\\p{L}\\p{N}]+".toRegex()

/** Lowercases, trims, and collapses punctuation to spaces so identity terms compare consistently. */
internal fun normalizedIdentityText(text: String): String = text.trim().lowercase().replace(NON_WORD_REGEX, " ")

internal fun calculateTextSimilarity(
    str1: String,
    str2: String,
): Double {
    if (str1 == str2) return 1.0
    if (str1.isEmpty() || str2.isEmpty()) return 0.0

    val containsScore =
        when {
            str1.contains(str2) || str2.contains(str1) -> 0.8
            else -> 0.0
        }

    val maxLength = maxOf(str1.length, str2.length)
    val distance = levenshteinDistance(str1, str2)
    val distanceScore = 1.0 - (distance.toDouble() / maxLength)

    return maxOf(containsScore, distanceScore)
}

/**
 * Returns true when a lyrics line plausibly references the track title or one of the artists.
 * Uses exact or boundary-aware containment, token coverage for multi-word terms, and fuzzy
 * similarity so minor punctuation or spelling differences still match.
 */
internal fun lyricsLineMatchesIdentity(
    line: String,
    trackTitle: String,
    trackArtist: String,
): Boolean {
    val normalizedLine = normalizedIdentityText(line)
    if (normalizedLine.isEmpty()) return false
    if (identityTermMatches(normalizedLine, trackTitle)) return true
    return artistIdentityTerms(trackArtist).any { identityTermMatches(normalizedLine, it) }
}

private fun artistIdentityTerms(trackArtist: String): List<String> =
    trackArtist
        .split(",", "、", "/")
        .map { it.trim() }
        .filter { it.isNotBlank() }

/**
 * Positive score when a lyrics excerpt references the track title or artist within its first few
 * non-blank lines, 0 when it never does. A zero is neutral (possible instrumental or foreign-script
 * lyrics), never a rejection: callers must only use it as a weighting, not as a hard filter.
 */
internal fun lyricsContentIdentityScore(
    text: String,
    trackTitle: String,
    trackArtist: String,
): Int {
    val excerpt = text.lines().filter { it.isNotBlank() }.take(LYRICS_IDENTITY_CHECK_LINE_LIMIT)
    return if (excerpt.any { lyricsLineMatchesIdentity(it, trackTitle, trackArtist) }) LYRICS_IDENTITY_MATCH_BONUS else 0
}

/** Similarity of a track candidate (title/artist) against the queried track metadata. */
internal fun lyricsCandidateIdentitySimilarity(
    candidateTitle: String?,
    candidateArtist: String?,
    trackTitle: String,
    trackArtist: String,
): Double {
    var total = 0.0
    var parts = 0
    if (!candidateTitle.isNullOrBlank()) {
        total += calculateTextSimilarity(normalizedIdentityText(trackTitle), normalizedIdentityText(candidateTitle))
        parts++
    }
    val trackArtistTerms = artistIdentityTerms(trackArtist)
    if (!candidateArtist.isNullOrBlank() && trackArtistTerms.isNotEmpty()) {
        val candidateArtistText = normalizedIdentityText(candidateArtist)
        total += trackArtistTerms.maxOf { calculateTextSimilarity(normalizedIdentityText(it), candidateArtistText) }
        parts++
    }
    return if (parts == 0) 0.0 else total / parts
}

internal fun lyricsDurationPenalty(
    candidateDurationSeconds: Int?,
    trackDurationSeconds: Int?,
    windowSeconds: Int,
): Double {
    val expected = trackDurationSeconds?.takeIf { it > 0 } ?: return 0.0
    val candidate = candidateDurationSeconds ?: return 0.0
    return abs(candidate - expected).coerceAtMost(windowSeconds).toDouble() / windowSeconds
}

private fun identityTermMatches(
    normalizedLine: String,
    rawTerm: String,
): Boolean {
    val normalizedTerm = normalizedIdentityText(rawTerm).trim()
    if (normalizedTerm.length < IDENTITY_TERM_MIN_LENGTH) return false

    if (containsIdentityTerm(normalizedLine, normalizedTerm)) return true

    val tokens = normalizedTerm.split(WHITESPACE_REGEX).filter { it.length >= IDENTITY_TERM_MIN_LENGTH }
    if (tokens.size >= 2) {
        val covered = tokens.count { normalizedLine.contains(it) }
        return covered.toDouble() / tokens.size >= IDENTITY_TOKEN_COVERAGE_THRESHOLD
    }
    if (tokens.size == 1) {
        return calculateTextSimilarity(normalizedLine, tokens.single()) >= FUZZY_IDENTITY_SIMILARITY
    }
    return false
}

private fun containsIdentityTerm(
    haystack: String,
    term: String,
): Boolean =
    haystack.contains(term) &&
        (
            term.length >= UNAMBIGUOUS_CONTAINMENT_MIN_LENGTH ||
                term.any { it.code >= CJK_IDEOGRAPH_START } ||
                haystack.split(NON_WORD_REGEX).any { it == term }
        )

private fun levenshteinDistance(
    str1: String,
    str2: String,
): Int {
    val len1 = str1.length
    val len2 = str2.length
    val matrix = Array(len1 + 1) { IntArray(len2 + 1) }

    for (i in 0..len1) matrix[i][0] = i
    for (j in 0..len2) matrix[0][j] = j

    for (i in 1..len1) {
        for (j in 1..len2) {
            val cost = if (str1[i - 1] == str2[j - 1]) 0 else 1
            matrix[i][j] =
                minOf(
                    matrix[i - 1][j] + 1, // deletion
                    matrix[i][j - 1] + 1, // insertion
                    matrix[i - 1][j - 1] + cost, // substitution
                )
        }
    }

    return matrix[len1][len2]
}
