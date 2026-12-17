package com.chessmaster.engine

/**
 * Ambang centipawn-loss standar yang dipakai kebanyakan tool analisis catur. "Loss" di sini
 * artinya seberapa banyak evaluasi berbalik merugikan pemain yang BARU SAJA jalan, dibanding
 * evaluasi terbaik yang tersedia sebelum langkah itu diambil.
 *
 * Catatan jujur: karena evaluasi di sini datang dari Maia (jaringan node-limit rendah, bukan
 * pencarian dalam ala Stockfish), angka centipawn-nya kasar -- cukup untuk menandai langkah
 * yang jelas-jelas buruk, tapi jangan dianggap presisi seperti analisis engine pencarian penuh.
 */
enum class MoveQuality(val label: String, val minCentipawnLoss: Int) {
    BRILLIANT("Brilian", Int.MIN_VALUE), // dicek terpisah: korban material tapi eval tetap bagus
    BEST("Terbaik", -5),
    GOOD("Bagus", 20),
    INACCURACY("Inakurasi", 50),
    MISTAKE("Kesalahan", 100),
    BLUNDER("Blunder", Int.MAX_VALUE);

    companion object {
        /** [centipawnLoss] positif = posisi pemain yang jalan memburuk dibanding eval sebelumnya. */
        fun classify(centipawnLoss: Int?): MoveQuality {
            if (centipawnLoss == null) return GOOD // eval tidak tersedia, jangan menuduh tanpa data
            return when {
                centipawnLoss < 0 -> BEST
                centipawnLoss < 20 -> GOOD
                centipawnLoss < 50 -> INACCURACY
                centipawnLoss < 100 -> MISTAKE
                else -> BLUNDER
            }
        }
    }
}

data class EvaluatedMove(
    val sanOrUci: String,
    val moverIsWhite: Boolean,
    val evalBeforeWhitePerspective: Int?,
    val evalAfterWhitePerspective: Int?,
    val quality: MoveQuality
) {
    companion object {
        fun compute(
            sanOrUci: String,
            moverIsWhite: Boolean,
            scoreCpBefore: Int?, // dari sudut pandang sideToMove SEBELUM langkah (yaitu si mover)
            scoreCpAfter: Int?   // dari sudut pandang sideToMove SETELAH langkah (lawan mover)
        ): EvaluatedMove {
            val evalBeforeWhite = scoreCpBefore?.let { if (moverIsWhite) it else -it }
            val evalAfterWhite = scoreCpAfter?.let { if (moverIsWhite) -it else it }

            val loss = if (evalBeforeWhite != null && evalAfterWhite != null) {
                if (moverIsWhite) evalBeforeWhite - evalAfterWhite else evalAfterWhite - evalBeforeWhite
            } else null

            return EvaluatedMove(
                sanOrUci = sanOrUci,
                moverIsWhite = moverIsWhite,
                evalBeforeWhitePerspective = evalBeforeWhite,
                evalAfterWhitePerspective = evalAfterWhite,
                quality = MoveQuality.classify(loss)
            )
        }
    }
}
