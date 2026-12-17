package com.chessmaster.vision

import android.content.Context
import android.graphics.Bitmap
import org.opencv.android.Utils
import org.opencv.core.*
import org.opencv.imgproc.Imgproc
import org.opencv.features2d.ORB
import org.opencv.features2d.BFMatcher
import java.io.IOException

enum class DetectionSource { SCREENSHOT, CAMERA_PHOTO }

/** 'P','N','B','R','Q','K' putih, huruf kecil hitam, '.' kosong — urutan rank8->rank1, file a->h. */
data class BoardDetectionResult(
    val grid: Array<CharArray>, // [rank 0..7 = rank8..rank1][file 0..7 = a..h]
    val lowConfidenceCells: List<Pair<Int, Int>>, // (rank, file) yang perlu dikoreksi manual
    val source: DetectionSource
)

class BoardDetector(private val context: Context) {

    private val pieceTemplates: Map<Char, List<Mat>> by lazy { loadTemplates() }
    private val orb = ORB.create(500)
    private val matcher = BFMatcher.create(Core.NORM_HAMMING, true)

    /** Jalur screenshot: render board digital (lichess/chess.com) berwarna flat & konsisten,
     *  jadi template matching langsung sudah cukup akurat tanpa perlu CNN terlatih. */
    fun detectFromScreenshot(bitmap: Bitmap): BoardDetectionResult {
        val full = bitmapToMat(bitmap)
        val boardRegion = locateBoardRegionBySquareGrid(full)
        val cells = sliceInto64(boardRegion)
        return classifyCells(cells, DetectionSource.SCREENSHOT) { cellMat, templates ->
            matchByTemplate(cellMat, templates)
        }
    }

    /** Jalur kamera: perlu koreksi perspektif dan normalisasi cahaya dulu, lalu feature
     *  matching (ORB) yang lebih tahan terhadap rotasi/pencahayaan dibanding template mentah.
     *  Sel dengan confidence rendah ditandai untuk dikoreksi manual di UI -- untuk set bidak
     *  non-standar, classical CV tanpa model terlatih tidak akan 100% akurat, dan itu jujur
     *  lebih baik daripada menebak diam-diam. */
    fun detectFromCameraPhoto(bitmap: Bitmap): BoardDetectionResult {
        val full = bitmapToMat(bitmap)
        val warped = correctPerspective(full)
        val normalized = normalizeLighting(warped)
        val cells = sliceInto64(normalized)
        return classifyCells(cells, DetectionSource.CAMERA_PHOTO) { cellMat, templates ->
            matchByOrbFeatures(cellMat, templates)
        }
    }

    // ---------- Board localization ----------

    private fun locateBoardRegionBySquareGrid(full: Mat): Mat {
        val gray = Mat()
        Imgproc.cvtColor(full, gray, Imgproc.COLOR_BGR2GRAY)
        val edges = Mat()
        Imgproc.Canny(gray, edges, 50.0, 150.0)

        val contours = ArrayList<MatOfPoint>()
        Imgproc.findContours(edges, contours, Mat(), Imgproc.RETR_EXTERNAL, Imgproc.CHAIN_APPROX_SIMPLE)

        val boardContour = contours.maxByOrNull { Imgproc.contourArea(it) }
            ?: throw BoardNotFoundException("Tidak ada kontur persegi yang cukup besar ditemukan di screenshot.")

        val rect = Imgproc.boundingRect(boardContour)
        require(rect.width > 100 && rect.height > 100) {
            "Area terdeteksi terlalu kecil untuk papan catur."
        }
        return Mat(full, rect)
    }

    private fun correctPerspective(full: Mat): Mat {
        val gray = Mat()
        Imgproc.cvtColor(full, gray, Imgproc.COLOR_BGR2GRAY)
        Imgproc.GaussianBlur(gray, gray, Size(5.0, 5.0), 0.0)
        val edges = Mat()
        Imgproc.Canny(gray, edges, 50.0, 150.0)
        Imgproc.dilate(edges, edges, Mat())

        val contours = ArrayList<MatOfPoint>()
        Imgproc.findContours(edges, contours, Mat(), Imgproc.RETR_EXTERNAL, Imgproc.CHAIN_APPROX_SIMPLE)

        val largest = contours.maxByOrNull { Imgproc.contourArea(it) }
            ?: throw BoardNotFoundException("Tidak ada tepi papan yang terdeteksi di foto. Coba ambil ulang dengan papan memenuhi bingkai dan cahaya merata.")

        val corners = approximateQuadrilateral(largest)
            ?: throw BoardNotFoundException("Papan terdeteksi tapi bentuknya tidak persegi empat yang jelas. Ambil foto lebih tegak lurus ke papan.")

        val size = 800.0
        val dst = MatOfPoint2f(
            Point(0.0, 0.0), Point(size, 0.0), Point(size, size), Point(0.0, size)
        )
        val transform = Imgproc.getPerspectiveTransform(corners, dst)
        val warped = Mat()
        Imgproc.warpPerspective(full, warped, transform, Size(size, size))
        return warped
    }

    private fun approximateQuadrilateral(contour: MatOfPoint): MatOfPoint2f? {
        val contour2f = MatOfPoint2f(*contour.toArray())
        val approx = MatOfPoint2f()
        val perimeter = Imgproc.arcLength(contour2f, true)
        Imgproc.approxPolyDP(contour2f, approx, 0.02 * perimeter, true)
        if (approx.toArray().size != 4) return null
        return orderCorners(approx)
    }

    private fun orderCorners(quad: MatOfPoint2f): MatOfPoint2f {
        val pts = quad.toArray()
        val sumSorted = pts.sortedBy { it.x + it.y }
        val topLeft = sumSorted.first()
        val bottomRight = sumSorted.last()
        val diffSorted = pts.sortedBy { it.y - it.x }
        val topRight = diffSorted.first()
        val bottomLeft = diffSorted.last()
        return MatOfPoint2f(topLeft, topRight, bottomRight, bottomLeft)
    }

    private fun normalizeLighting(mat: Mat): Mat {
        val lab = Mat()
        Imgproc.cvtColor(mat, lab, Imgproc.COLOR_BGR2Lab)
        val channels = ArrayList<Mat>()
        Core.split(lab, channels)
        val clahe = Imgproc.createCLAHE(2.0, Size(8.0, 8.0))
        clahe.apply(channels[0], channels[0])
        Core.merge(channels, lab)
        val result = Mat()
        Imgproc.cvtColor(lab, result, Imgproc.COLOR_Lab2BGR)
        return result
    }

    // ---------- Cell slicing & classification ----------

    private fun sliceInto64(board: Mat): Array<Array<Mat>> {
        val cellW = board.cols() / 8
        val cellH = board.rows() / 8
        return Array(8) { rank ->
            Array(8) { file ->
                Mat(board, Rect(file * cellW, rank * cellH, cellW, cellH))
            }
        }
    }

    private fun classifyCells(
        cells: Array<Array<Mat>>,
        source: DetectionSource,
        classifier: (Mat, Map<Char, List<Mat>>) -> ClassificationResult
    ): BoardDetectionResult {
        val grid = Array(8) { CharArray(8) { '.' } }
        val lowConfidence = mutableListOf<Pair<Int, Int>>()

        for (rank in 0 until 8) {
            for (file in 0 until 8) {
                val cellMat = cells[rank][file]
                if (isCellEmpty(cellMat)) {
                    grid[rank][file] = '.'
                    continue
                }
                val result = classifier(cellMat, pieceTemplates)
                grid[rank][file] = result.piece
                if (result.confidence < CONFIDENCE_THRESHOLD) {
                    lowConfidence.add(rank to file)
                }
            }
        }
        return BoardDetectionResult(grid, lowConfidence, source)
    }

    private fun isCellEmpty(cellMat: Mat): Boolean {
        val gray = Mat()
        Imgproc.cvtColor(cellMat, gray, Imgproc.COLOR_BGR2GRAY)
        val stddev = MatOfDouble()
        val mean = MatOfDouble()
        Core.meanStdDev(gray, mean, stddev)
        // Kotak kosong (satu warna solid +/- bayangan ringan) punya stddev piksel rendah.
        return stddev.toArray().first() < EMPTY_CELL_STDDEV_THRESHOLD
    }

    data class ClassificationResult(val piece: Char, val confidence: Double)

    private fun matchByTemplate(cellMat: Mat, templates: Map<Char, List<Mat>>): ClassificationResult {
        var bestPiece = '?'
        var bestScore = -1.0
        val gray = Mat()
        Imgproc.cvtColor(cellMat, gray, Imgproc.COLOR_BGR2GRAY)

        for ((piece, variants) in templates) {
            for (template in variants) {
                val resized = Mat()
                Imgproc.resize(template, resized, gray.size())
                val result = Mat()
                Imgproc.matchTemplate(gray, resized, result, Imgproc.TM_CCOEFF_NORMED)
                val minMax = Core.minMaxLoc(result)
                if (minMax.maxVal > bestScore) {
                    bestScore = minMax.maxVal
                    bestPiece = piece
                }
            }
        }
        return ClassificationResult(bestPiece, bestScore)
    }

    private fun matchByOrbFeatures(cellMat: Mat, templates: Map<Char, List<Mat>>): ClassificationResult {
        val gray = Mat()
        Imgproc.cvtColor(cellMat, gray, Imgproc.COLOR_BGR2GRAY)
        val keypoints = MatOfKeyPoint()
        val descriptors = Mat()
        orb.detectAndCompute(gray, Mat(), keypoints, descriptors)

        if (descriptors.empty()) return ClassificationResult('?', 0.0)

        var bestPiece = '?'
        var bestScore = Double.MAX_VALUE // jarak makin kecil makin cocok
        for ((piece, variants) in templates) {
            for (template in variants) {
                val tKeypoints = MatOfKeyPoint()
                val tDescriptors = Mat()
                orb.detectAndCompute(template, Mat(), tKeypoints, tDescriptors)
                if (tDescriptors.empty()) continue

                val matches = MatOfDMatch()
                matcher.match(descriptors, tDescriptors, matches)
                val avgDistance = matches.toArray().map { it.distance }.average()
                if (avgDistance < bestScore) {
                    bestScore = avgDistance
                    bestPiece = piece
                }
            }
        }
        // Konversi jarak (makin kecil makin baik) ke skor confidence 0..1 kasar.
        val confidence = (1.0 - (bestScore / MAX_EXPECTED_ORB_DISTANCE)).coerceIn(0.0, 1.0)
        return ClassificationResult(bestPiece, confidence)
    }

    // ---------- Templates ----------

    private fun loadTemplates(): Map<Char, List<Mat>> {
        val pieces = charArrayOf('P', 'N', 'B', 'R', 'Q', 'K', 'p', 'n', 'b', 'r', 'q', 'k')
        val result = mutableMapOf<Char, List<Mat>>()
        for (piece in pieces) {
            val variants = mutableListOf<Mat>()
            // "generated" selalu ada (dibuat dari glyph Unicode catur, lihat gen_piece_templates.py
            // di root repo -- jadi tidak perlu upload manual apa pun untuk mulai bisa dipakai).
            // Tema lain bersifat opsional: kalau user menambah foldernya sendiri nanti
            // (mis. screenshot tema asli lichess/chess.com), otomatis ikut dicoba juga.
            for (theme in listOf("generated", "lichess_merida", "chesscom_neo", "wood_staunton")) {
                val path = "piece_templates/$theme/${pieceAssetCode(piece)}.png"
                try {
                    context.assets.open(path).use { stream ->
                        val bmp = android.graphics.BitmapFactory.decodeStream(stream)
                        variants.add(bitmapToMat(bmp))
                    }
                } catch (_: IOException) {
                    // tema ini tidak punya aset untuk bidak ini -- lewati, bukan fatal
                }
            }
            result[piece] = variants
        }
        return result
    }

    private fun pieceAssetCode(piece: Char): String {
        val color = if (piece.isUpperCase()) "w" else "b"
        return "$color${piece.uppercaseChar()}"
    }

    private fun bitmapToMat(bitmap: Bitmap): Mat {
        val mat = Mat()
        Utils.bitmapToMat(bitmap, mat)
        Imgproc.cvtColor(mat, mat, Imgproc.COLOR_RGBA2BGR)
        return mat
    }

    companion object {
        private const val EMPTY_CELL_STDDEV_THRESHOLD = 12.0
        private const val CONFIDENCE_THRESHOLD = 0.55
        private const val MAX_EXPECTED_ORB_DISTANCE = 80.0
    }
}

class BoardNotFoundException(message: String) : Exception(message)
