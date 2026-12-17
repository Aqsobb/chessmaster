package com.chessmaster.vision

/**
 * Giliran dan hak rokade tidak bisa dibaca dari gambar papan saja, jadi diminta eksplisit
 * dari user lewat UI (toggle sederhana) alih-alih ditebak.
 */
data class BoardMetadata(
    val sideToMove: Char = 'w', // 'w' atau 'b'
    val whiteCanCastleKingside: Boolean = true,
    val whiteCanCastleQueenside: Boolean = true,
    val blackCanCastleKingside: Boolean = true,
    val blackCanCastleQueenside: Boolean = true,
    val enPassantTarget: String = "-" // mis. "e3", atau "-" jika tidak ada
)

object FenBuilder {

    fun build(grid: Array<CharArray>, meta: BoardMetadata): String {
        require(grid.size == 8 && grid.all { it.size == 8 }) {
            "Grid harus 8x8, didapat ${grid.size}x${grid.getOrNull(0)?.size}"
        }

        val placement = (0 until 8).joinToString("/") { rank ->
            var emptyRun = 0
            val sb = StringBuilder()
            for (file in 0 until 8) {
                val piece = grid[rank][file]
                if (piece == '.') {
                    emptyRun++
                } else {
                    if (emptyRun > 0) {
                        sb.append(emptyRun)
                        emptyRun = 0
                    }
                    sb.append(piece)
                }
            }
            if (emptyRun > 0) sb.append(emptyRun)
            sb.toString()
        }

        val castling = buildString {
            if (meta.whiteCanCastleKingside) append('K')
            if (meta.whiteCanCastleQueenside) append('Q')
            if (meta.blackCanCastleKingside) append('k')
            if (meta.blackCanCastleQueenside) append('q')
        }.ifEmpty { "-" }

        // Halfmove clock dan fullmove number tidak bisa dibaca dari gambar; default aman
        // untuk kebutuhan "sarankan langkah berikutnya" (tidak memengaruhi legalitas gerak biasa).
        return "$placement ${meta.sideToMove} $castling ${meta.enPassantTarget} 0 1"
    }

    /** Validasi dasar sebelum dikirim ke engine: tepat satu raja tiap warna. */
    fun validate(grid: Array<CharArray>): List<String> {
        val errors = mutableListOf<String>()
        val whiteKings = grid.sumOf { row -> row.count { it == 'K' } }
        val blackKings = grid.sumOf { row -> row.count { it == 'k' } }
        if (whiteKings != 1) errors.add("Raja putih terdeteksi $whiteKings kali, seharusnya tepat 1.")
        if (blackKings != 1) errors.add("Raja hitam terdeteksi $blackKings kali, seharusnya tepat 1.")
        return errors
    }
}
