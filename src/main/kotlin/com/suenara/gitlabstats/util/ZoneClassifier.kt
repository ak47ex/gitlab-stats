package com.suenara.gitlabstats.util

/**
 * Assigns each entry a zone relative to the team median, instead of relying on its
 * exact rank.
 *
 * Rationale: positions in a leaderboard are only meaningful at the very top. In the
 * middle of the pack neighbours differ by single points while the leaders differ by
 * hundreds, so the same person drifts many places between periods without changing how
 * they work. A zone says "around the team median" or "well below it", which stays
 * stable under that noise and is a statement one can actually defend in a review.
 *
 * The median is the anchor because it describes the team as it actually is: if everyone
 * does well, nobody is forced into the bottom zone. Fixed percentiles would always cut
 * off a bottom slice regardless of real performance, and gap-based splits do not work
 * here - score distributions are heavily skewed, all the large gaps sit at the top, and
 * the entire lower half ends up in one bucket.
 */
object ZoneClassifier {

    /** Default zone names, ordered from best to worst. */
    val DEFAULT_ZONE_NAMES = listOf("лидеры", "выше нормы", "в норме", "ниже нормы")

    /**
     * Default cut points, as multiples of the median score, ordered from best to worst.
     * With the defaults: >= 2x median is the top zone, >= 1.3x the next, >= 0.6x the
     * middle one, and anything below that is the bottom zone.
     *
     * Tuned against real data (04.08.2026 half-year, 3 teams): produces a usable spread
     * instead of collapsing most of the team into one bucket.
     */
    val DEFAULT_MEDIAN_MULTIPLIERS = listOf(2.0, 1.3, 0.6)

    /**
     * Assigns a zone name to each score, preserving input order.
     *
     * @param scores scores in the same order as the ranked entries (order is irrelevant,
     *   the result is aligned with the input)
     * @param zoneNames zone labels from best to worst; at least one
     * @param medianMultipliers descending cut points as multiples of the median; a score
     *   lands in the first zone whose cut point it clears. The number of cut points is
     *   what actually decides how many zones exist: N multipliers produce N+1 zones, so
     *   passing fewer than `zoneNames.size - 1` simply means the trailing labels before
     *   the last one go unused. Extra multipliers beyond that are ignored.
     * @return list of zone names aligned with the input order
     */
    fun classify(
        scores: List<Double>,
        zoneNames: List<String> = DEFAULT_ZONE_NAMES,
        medianMultipliers: List<Double> = DEFAULT_MEDIAN_MULTIPLIERS
    ): List<String> {
        require(zoneNames.isNotEmpty()) { "zoneNames must not be empty" }
        if (scores.isEmpty()) return emptyList()

        val bottomZone = zoneNames.last()
        val medianScore = median(scores)

        // A non-positive median gives no usable scale (everyone at zero, or a team deep
        // in the negatives): every multiple of it collapses onto the same cut point.
        if (medianScore <= 0.0) return List(scores.size) { bottomZone }

        // Cut points, high to low, so the lookup below can stop at the first match.
        val cutPoints = medianMultipliers
            .sortedDescending()
            .take(zoneNames.size - 1)
            .map { it * medianScore }

        return scores.map { score ->
            val zoneIndex = cutPoints.indexOfFirst { score >= it }
            if (zoneIndex >= 0) zoneNames[zoneIndex] else bottomZone
        }
    }

    private fun median(values: List<Double>): Double {
        if (values.isEmpty()) return 0.0
        val sorted = values.sorted()
        val mid = sorted.size / 2
        return if (sorted.size % 2 == 0) {
            (sorted[mid - 1] + sorted[mid]) / 2.0
        } else {
            sorted[mid]
        }
    }
}
