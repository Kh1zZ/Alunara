/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */
package moe.rukamori.archivetune.lrclib.models

import kotlinx.serialization.Serializable
import kotlin.math.abs

private const val MAX_DURATION_MATCH_WINDOW_SECONDS = 5
private const val MIN_IDENTITY_SIMILARITY = 0.5

@Serializable
data class Track(
    val id: Int,
    val trackName: String,
    val artistName: String,
    val duration: Double,
    val plainLyrics: String?,
    val syncedLyrics: String?,
)

internal fun List<Track>.bestMatchingFor(
    duration: Int,
    trackName: String? = null,
    artistName: String? = null,
): Track? {
    if (isEmpty()) return null

    if (duration == -1) {
        if (trackName != null && artistName != null) {
            return findBestMatch(trackName, artistName)
        }
        return firstOrNull { it.syncedLyrics != null } ?: firstOrNull()
    }

    val candidates = filter { abs(it.duration.toInt() - duration) <= MAX_DURATION_MATCH_WINDOW_SECONDS }
    if (candidates.isEmpty()) return null

    // Identity (title/artist) dominates the duration delta: a candidate whose title matches wins
    // over a closer-duration candidate whose title does not, as long as both stay within the window.
    return candidates
        .sortedWith(
            compareBy<Track> { if (identitySimilarity(it, trackName, artistName) >= MIN_IDENTITY_SIMILARITY) 0 else 1 }
                .thenBy { abs(it.duration.toInt() - duration) }
                .thenByDescending { it.syncedLyrics != null },
        )
        .first()
}

private fun Track.identitySimilarity(
    trackName: String?,
    artistName: String?,
): Double {
    var total = 0.0
    var parts = 0
    if (!trackName.isNullOrBlank()) {
        total += calculateSimilarity(trackName.trim().lowercase(), this.trackName.trim().lowercase())
        parts++
    }
    if (!artistName.isNullOrBlank()) {
        total += calculateSimilarity(artistName.trim().lowercase(), this.artistName.trim().lowercase())
        parts++
    }
    // Without any identity hint, treat every candidate as equally plausible so duration decides.
    return if (parts == 0) 1.0 else total / parts
}

private fun List<Track>.findBestMatch(
    trackName: String,
    artistName: String,
): Track? {
    val normalizedTrackName = trackName.trim().lowercase()
    val normalizedArtistName = artistName.trim().lowercase()

    return maxByOrNull { track ->
        var score = 0.0

        val trackNameSimilarity =
            calculateSimilarity(
                normalizedTrackName,
                track.trackName.trim().lowercase(),
            )

        val artistNameSimilarity =
            calculateSimilarity(
                normalizedArtistName,
                track.artistName.trim().lowercase(),
            )

        score = (trackNameSimilarity + artistNameSimilarity) / 2.0

        if (track.syncedLyrics != null) score += 0.1

        score
    }?.takeIf { track ->
        val trackNameSimilarity =
            calculateSimilarity(
                normalizedTrackName,
                track.trackName.trim().lowercase(),
            )
        val artistNameSimilarity =
            calculateSimilarity(
                normalizedArtistName,
                track.artistName.trim().lowercase(),
            )

        (trackNameSimilarity + artistNameSimilarity) / 2.0 > 0.6
    }
}

internal fun calculateSimilarity(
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
