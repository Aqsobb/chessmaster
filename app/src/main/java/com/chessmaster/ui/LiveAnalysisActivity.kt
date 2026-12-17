package com.chessmaster.ui

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.chessmaster.databinding.ActivityLiveAnalysisBinding
import com.chessmaster.engine.EloWeights
import com.chessmaster.engine.EvaluatedMove
import com.chessmaster.engine.MaiaEngine
import com.chessmaster.engine.MoveQuality
import com.github.bhlangonijr.chesslib.Board
import com.github.bhlangonijr.chesslib.Side
import com.github.bhlangonijr.chesslib.Square
import com.github.bhlangonijr.chesslib.move.Move
import kotlinx.coroutines.launch

/**
 * Mode Latihan: papan interaktif di dalam app sendiri, Maia memberi evaluasi + saran langkah
 * setelah tiap gerakan. Ini BUKAN overlay terhadap app lain -- semua terjadi di papan internal
 * app ini, jadi tidak menyentuh batasan fair-play yang sudah ditetapkan untuk pertandingan
 * rated di Chess.com/Lichess.
 *
 * Dua mode:
 *  - LAWAN_MAIA: user jalan satu sisi, Maia otomatis jalan sisi satunya.
 *  - ANALISIS_SENDIRI: user jalan kedua sisi (misal replay/latihan dari posisi tertentu),
 *    Maia cuma kasih evaluasi + saran, tidak otomatis jalan.
 */
enum class LiveMode { LAWAN_MAIA, ANALISIS_SENDIRI }

class LiveAnalysisActivity : AppCompatActivity() {

    private lateinit var binding: ActivityLiveAnalysisBinding
    private lateinit var maiaEngine: MaiaEngine
    private val board = Board() // posisi awal standar; bisa di-set dari FEN hasil deteksi foto

    private var mode = LiveMode.LAWAN_MAIA
    private var selectedElo = 1500
    private var maiaPlaysSide = Side.BLACK

    private val moveHistory = mutableListOf<EvaluatedMove>()
    private var lastEvalCpFromSideToMove: Int? = null // eval posisi saat ini, sudut pandang sideToMove

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityLiveAnalysisBinding.inflate(layoutInflater)
        setContentView(binding.root)

        maiaEngine = MaiaEngine(this)

        intent.getStringExtra(EXTRA_START_FEN)?.let { fen ->
            board.loadFromFen(fen)
        }
        selectedElo = intent.getIntExtra(EXTRA_ELO, 1500)
        mode = if (intent.getBooleanExtra(EXTRA_SELF_ANALYSIS, false)) {
            LiveMode.ANALISIS_SENDIRI
        } else {
            LiveMode.LAWAN_MAIA
        }

        binding.boardView.board = board
        binding.boardView.onMoveAttempted = { from, to -> attemptMove(from, to) }
        binding.tvModeLabel.text = if (mode == LiveMode.LAWAN_MAIA) {
            getString(com.chessmaster.R.string.mode_vs_maia, selectedElo)
        } else {
            getString(com.chessmaster.R.string.mode_self_analysis, selectedElo)
        }

        lifecycleScope.launch {
            maiaEngine.start(selectedElo)
            refreshLiveEval()
            maybeTriggerMaiaAutoMove()
        }
    }

    private fun attemptMove(from: Square, to: Square) {
        val legalMove = board.legalMoves().find { it.from == from && it.to == to }
        if (legalMove == null) {
            binding.tvStatus.text = getString(com.chessmaster.R.string.status_illegal_move)
            return
        }
        playMove(legalMove)
    }

    private fun playMove(move: Move) {
        val moverIsWhite = board.sideToMove == Side.WHITE
        val evalBefore = lastEvalCpFromSideToMove

        board.doMove(move)
        binding.boardView.invalidate()

        lifecycleScope.launch {
            try {
                val afterSuggestion = maiaEngine.suggestMove(board.fen)
                val evaluated = EvaluatedMove.compute(
                    sanOrUci = move.toString(),
                    moverIsWhite = moverIsWhite,
                    scoreCpBefore = evalBefore,
                    scoreCpAfter = afterSuggestion.approxCentipawn
                )
                moveHistory.add(evaluated)
                lastEvalCpFromSideToMove = afterSuggestion.approxCentipawn

                renderMoveFeedback(evaluated, afterSuggestion.bestMoveUci)
                maybeTriggerMaiaAutoMove()
            } catch (e: Exception) {
                binding.tvStatus.text = getString(com.chessmaster.R.string.status_error, e.message ?: "unknown")
            }
        }
    }

    private suspend fun refreshLiveEval() {
        try {
            val suggestion = maiaEngine.suggestMove(board.fen)
            lastEvalCpFromSideToMove = suggestion.approxCentipawn
            binding.tvSuggestion.text = getString(
                com.chessmaster.R.string.live_suggestion_format, suggestion.bestMoveUci
            )
            binding.tvEval.text = formatEval(suggestion.approxCentipawn, board.sideToMove == Side.WHITE)
        } catch (e: Exception) {
            binding.tvStatus.text = getString(com.chessmaster.R.string.status_error, e.message ?: "unknown")
        }
    }

    private fun maybeTriggerMaiaAutoMove() {
        if (mode != LiveMode.LAWAN_MAIA) return
        if (board.sideToMove != maiaPlaysSide) return
        if (board.isMated || board.isDraw) return

        lifecycleScope.launch {
            try {
                val suggestion = maiaEngine.suggestMove(board.fen)
                val maiaMove = board.legalMoves().find { it.toString().equals(suggestion.bestMoveUci, ignoreCase = true) }
                if (maiaMove != null) {
                    playMove(maiaMove)
                }
            } catch (e: Exception) {
                binding.tvStatus.text = getString(com.chessmaster.R.string.status_error, e.message ?: "unknown")
            }
        }
    }

    private fun renderMoveFeedback(evaluated: EvaluatedMove, nextBestMoveUci: String) {
        val qualityLabel = evaluated.quality.label
        binding.tvStatus.text = getString(
            com.chessmaster.R.string.move_quality_format, evaluated.sanOrUci, qualityLabel
        )
        binding.tvEval.text = formatEval(
            evaluated.evalAfterWhitePerspective?.let { if (board.sideToMove == Side.WHITE) it else -it },
            board.sideToMove == Side.WHITE
        )
        binding.tvSuggestion.text = getString(
            com.chessmaster.R.string.live_suggestion_format, nextBestMoveUci
        )

        if (board.isMated) {
            val winner = if (board.sideToMove == Side.WHITE) "Hitam" else "Putih"
            binding.tvStatus.text = getString(com.chessmaster.R.string.status_checkmate, winner)
        } else if (board.isDraw) {
            binding.tvStatus.text = getString(com.chessmaster.R.string.status_draw)
        }
    }

    private fun formatEval(scoreCpFromSideToMove: Int?, isWhiteToMove: Boolean): String {
        if (scoreCpFromSideToMove == null) return getString(com.chessmaster.R.string.eval_unknown)
        val whiteEval = if (isWhiteToMove) scoreCpFromSideToMove else -scoreCpFromSideToMove
        val pawns = whiteEval / 100.0
        val sign = if (pawns >= 0) "+" else ""
        return getString(com.chessmaster.R.string.eval_format, "$sign%.2f".format(pawns))
    }

    override fun onDestroy() {
        super.onDestroy()
        lifecycleScope.launch { maiaEngine.stop() }
    }

    companion object {
        const val EXTRA_START_FEN = "extra_start_fen"
        const val EXTRA_ELO = "extra_elo"
        const val EXTRA_SELF_ANALYSIS = "extra_self_analysis"
    }
}
