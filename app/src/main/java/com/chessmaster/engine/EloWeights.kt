package com.chessmaster.engine

/**
 * Maia dirilis sebagai satu set jaringan lc0 terpisah, masing-masing dilatih untuk meniru
 * gaya main manusia pada satu pita rating tertentu (bukan satu net yang di-scale).
 * File .pb.gz harus ditaruh manual di assets/maia/ (lihat README.md) karena lisensinya
 * mengharuskan diunduh langsung dari rilis resmi, bukan dibundel otomatis di sini.
 */
object EloWeights {

    // Level rating yang disediakan rilis publik Maia (CCRL-calibrated).
    private val AVAILABLE_LEVELS = intArrayOf(
        1100, 1200, 1300, 1400, 1500, 1600, 1700, 1800, 1900
    )

    data class WeightInfo(val elo: Int, val assetFileName: String)

    fun allLevels(): List<WeightInfo> =
        AVAILABLE_LEVELS.map { WeightInfo(it, "maia-$it.pb.gz") }

    /** Bulatkan ELO yang diminta user ke level Maia terdekat yang tersedia. */
    fun nearest(requestedElo: Int): WeightInfo {
        val closest = AVAILABLE_LEVELS.minByOrNull { kotlin.math.abs(it - requestedElo) }
            ?: AVAILABLE_LEVELS.first()
        return WeightInfo(closest, "maia-$closest.pb.gz")
    }

    fun minElo(): Int = AVAILABLE_LEVELS.first()
    fun maxElo(): Int = AVAILABLE_LEVELS.last()
}
