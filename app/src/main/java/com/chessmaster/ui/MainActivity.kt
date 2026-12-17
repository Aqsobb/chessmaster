package com.chessmaster.ui

import android.app.AlertDialog
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.widget.ArrayAdapter
import android.widget.SeekBar
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.chessmaster.R
import com.chessmaster.databinding.ActivityMainBinding
import com.chessmaster.engine.EloWeights
import com.chessmaster.engine.MaiaEngine
import com.chessmaster.vision.BoardDetectionResult
import com.chessmaster.vision.BoardDetector
import com.chessmaster.vision.BoardMetadata
import com.chessmaster.vision.BoardNotFoundException
import com.chessmaster.vision.DetectionSource
import com.chessmaster.vision.FenBuilder
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var boardDetector: BoardDetector
    private lateinit var maiaEngine: MaiaEngine

    private var lastDetection: BoardDetectionResult? = null
    private var selectedElo: Int = 1500
    private var sideToMove: Char = 'w'

    private val takePhoto = registerForActivityResult(ActivityResultContracts.TakePicturePreview()) { bitmap ->
        bitmap?.let { handleCapturedImage(it, DetectionSource.CAMERA_PHOTO) }
    }

    private val pickImage = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        uri?.let {
            val bitmap = MediaStore.Images.Media.getBitmap(contentResolver, it)
            handleCapturedImage(bitmap, DetectionSource.SCREENSHOT)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        boardDetector = BoardDetector(this)
        maiaEngine = MaiaEngine(this)

        setupEloSlider()
        setupSideToMoveToggle()

        binding.btnCamera.setOnClickListener { takePhoto.launch(null) }
        binding.btnImportScreenshot.setOnClickListener { pickImage.launch("image/*") }
        binding.btnSuggestMove.setOnClickListener { requestMaiaSuggestion() }
        binding.btnLiveAnalysis.setOnClickListener { openLiveAnalysis() }

        binding.btnSuggestMove.isEnabled = false
        binding.tvStatus.text = getString(R.string.status_idle)
    }

    private fun setupEloSlider() {
        binding.seekElo.max = EloWeights.maxElo() - EloWeights.minElo()
        binding.seekElo.progress = selectedElo - EloWeights.minElo()
        updateEloLabel()
        binding.seekElo.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                selectedElo = EloWeights.nearest(EloWeights.minElo() + progress).elo
                updateEloLabel()
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })
    }

    private fun updateEloLabel() {
        binding.tvEloValue.text = getString(R.string.elo_label_format, selectedElo)
    }

    private fun setupSideToMoveToggle() {
        binding.toggleSideToMove.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked) return@addOnButtonCheckedListener
            sideToMove = if (checkedId == R.id.btnWhiteToMove) 'w' else 'b'
        }
    }

    private fun handleCapturedImage(bitmap: Bitmap, source: DetectionSource) {
        binding.imagePreview.setImageBitmap(bitmap)
        binding.tvStatus.text = getString(R.string.status_detecting)
        binding.btnSuggestMove.isEnabled = false

        lifecycleScope.launch {
            try {
                val result = when (source) {
                    DetectionSource.SCREENSHOT -> boardDetector.detectFromScreenshot(bitmap)
                    DetectionSource.CAMERA_PHOTO -> boardDetector.detectFromCameraPhoto(bitmap)
                }
                lastDetection = result
                renderGridPreview(result)

                if (result.lowConfidenceCells.isNotEmpty()) {
                    binding.tvStatus.text = getString(
                        R.string.status_needs_correction, result.lowConfidenceCells.size
                    )
                    promptManualCorrection(result)
                } else {
                    binding.tvStatus.text = getString(R.string.status_detected_clean)
                    binding.btnSuggestMove.isEnabled = true
                }
            } catch (e: BoardNotFoundException) {
                binding.tvStatus.text = e.message
            } catch (e: Exception) {
                binding.tvStatus.text = getString(R.string.status_error, e.message ?: "unknown")
            }
        }
    }

    /** Sel dengan confidence rendah ditandai jelas ke user untuk dikoreksi, bukan ditebak diam-diam. */
    private fun promptManualCorrection(result: BoardDetectionResult) {
        val pieceOptions = arrayOf(".", "P", "N", "B", "R", "Q", "K", "p", "n", "b", "r", "q", "k")
        var index = 0

        fun showNext() {
            if (index >= result.lowConfidenceCells.size) {
                binding.tvStatus.text = getString(R.string.status_corrected)
                binding.btnSuggestMove.isEnabled = true
                return
            }
            val (rank, file) = result.lowConfidenceCells[index]
            val squareName = "${('a' + file)}${8 - rank}"

            AlertDialog.Builder(this)
                .setTitle(getString(R.string.correction_dialog_title, squareName))
                .setItems(pieceOptions.map { pieceDisplayName(it) }.toTypedArray()) { _, which ->
                    result.grid[rank][file] = pieceOptions[which].first()
                    index++
                    renderGridPreview(result)
                    showNext()
                }
                .setCancelable(false)
                .show()
        }
        showNext()
    }

    private fun pieceDisplayName(code: String): String = when (code) {
        "." -> getString(R.string.piece_empty)
        else -> code
    }

    private fun renderGridPreview(result: BoardDetectionResult) {
        val boardText = result.grid.joinToString("\n") { row -> row.joinToString(" ") }
        binding.tvGridPreview.text = boardText
    }

    private fun requestMaiaSuggestion() {
        val detection = lastDetection ?: return
        val errors = FenBuilder.validate(detection.grid)
        if (errors.isNotEmpty()) {
            binding.tvStatus.text = errors.joinToString("\n")
            return
        }

        val fen = FenBuilder.build(detection.grid, BoardMetadata(sideToMove = sideToMove))
        binding.tvStatus.text = getString(R.string.status_thinking, selectedElo)
        binding.btnSuggestMove.isEnabled = false

        lifecycleScope.launch {
            try {
                if (!maiaEngine.isRunning) {
                    maiaEngine.start(selectedElo)
                }
                val suggestion = maiaEngine.suggestMove(fen)
                binding.tvStatus.text = getString(
                    R.string.status_suggestion, suggestion.elo, suggestion.bestMoveUci
                )
            } catch (e: Exception) {
                binding.tvStatus.text = getString(R.string.status_error, e.message ?: "unknown")
            } finally {
                binding.btnSuggestMove.isEnabled = true
            }
        }
    }

    /** Masuk ke mode Analisis Live -- pakai posisi hasil deteksi kalau ada & valid, kalau
     *  belum pernah deteksi sama sekali mulai dari posisi awal standar. */
    private fun openLiveAnalysis() {
        val detection = lastDetection
        val startFen = if (detection != null && FenBuilder.validate(detection.grid).isEmpty()) {
            FenBuilder.build(detection.grid, BoardMetadata(sideToMove = sideToMove))
        } else {
            null // LiveAnalysisActivity otomatis pakai posisi awal standar kalau extra ini kosong
        }

        val intent = android.content.Intent(this, LiveAnalysisActivity::class.java).apply {
            putExtra(LiveAnalysisActivity.EXTRA_ELO, selectedElo)
            putExtra(LiveAnalysisActivity.EXTRA_SELF_ANALYSIS, false)
            startFen?.let { putExtra(LiveAnalysisActivity.EXTRA_START_FEN, it) }
        }
        startActivity(intent)
    }

    override fun onDestroy() {
        super.onDestroy()
        lifecycleScope.launch { maiaEngine.stop() }
    }
}
