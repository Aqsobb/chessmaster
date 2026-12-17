package com.chessmaster.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import com.github.bhlangonijr.chesslib.Board
import com.github.bhlangonijr.chesslib.Piece
import com.github.bhlangonijr.chesslib.Side
import com.github.bhlangonijr.chesslib.Square

/**
 * Papan ditampilkan selalu dari sudut pandang putih di bagian bawah (rank 1 di bawah).
 * Ketuk satu kotak untuk pilih bidak, ketuk kotak lain untuk coba gerak ke sana.
 */
class BoardView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    var board: Board? = null
        set(value) {
            field = value
            invalidate()
        }

    /** Dipanggil saat user coba menggerakkan bidak dari satu kotak ke kotak lain. */
    var onMoveAttempted: ((from: Square, to: Square) -> Unit)? = null

    private var selectedSquare: Square? = null
    private val lightPaint = Paint().apply { color = Color.parseColor("#EEEED2") }
    private val darkPaint = Paint().apply { color = Color.parseColor("#769656") }
    private val selectedPaint = Paint().apply { color = Color.parseColor("#88F6F669") }
    private val pieceBitmaps = mutableMapOf<Piece, Bitmap>()

    init {
        loadPieceBitmaps()
    }

    private fun loadPieceBitmaps() {
        val mapping = mapOf(
            Piece.WHITE_KING to "wK", Piece.WHITE_QUEEN to "wQ", Piece.WHITE_ROOK to "wR",
            Piece.WHITE_BISHOP to "wB", Piece.WHITE_KNIGHT to "wN", Piece.WHITE_PAWN to "wP",
            Piece.BLACK_KING to "bK", Piece.BLACK_QUEEN to "bQ", Piece.BLACK_ROOK to "bR",
            Piece.BLACK_BISHOP to "bB", Piece.BLACK_KNIGHT to "bN", Piece.BLACK_PAWN to "bP"
        )
        for ((piece, code) in mapping) {
            context.assets.open("piece_templates/generated/$code.png").use { stream ->
                pieceBitmaps[piece] = BitmapFactory.decodeStream(stream)
            }
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val b = board ?: return
        val cellSize = width / 8f

        for (rank in 0 until 8) {
            for (file in 0 until 8) {
                val isLight = (rank + file) % 2 == 0
                val left = file * cellSize
                // rank 0 di layar = rank 8 papan (sudut pandang putih di bawah)
                val top = rank * cellSize
                canvas.drawRect(left, top, left + cellSize, top + cellSize,
                    if (isLight) lightPaint else darkPaint)

                val square = screenCellToSquare(rank, file)
                if (square == selectedSquare) {
                    canvas.drawRect(left, top, left + cellSize, top + cellSize, selectedPaint)
                }

                val piece = b.getPiece(square)
                if (piece != Piece.NONE) {
                    pieceBitmaps[piece]?.let { bmp ->
                        val margin = cellSize * 0.08f
                        val dst = RectF(left + margin, top + margin, left + cellSize - margin, top + cellSize - margin)
                        canvas.drawBitmap(bmp, null, dst, null)
                    }
                }
            }
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.action != MotionEvent.ACTION_DOWN) return true
        val cellSize = width / 8f
        val file = (event.x / cellSize).toInt().coerceIn(0, 7)
        val rank = (event.y / cellSize).toInt().coerceIn(0, 7)
        val tapped = screenCellToSquare(rank, file)

        val currentlySelected = selectedSquare
        if (currentlySelected == null) {
            val b = board ?: return true
            if (b.getPiece(tapped) != Piece.NONE) {
                selectedSquare = tapped
                invalidate()
            }
        } else {
            if (tapped == currentlySelected) {
                selectedSquare = null
                invalidate()
            } else {
                onMoveAttempted?.invoke(currentlySelected, tapped)
                selectedSquare = null
                invalidate()
            }
        }
        return true
    }

    /** rank layar 0 (paling atas) = rank papan 8, file layar 0 (kiri) = file 'a'. */
    private fun screenCellToSquare(screenRank: Int, screenFile: Int): Square {
        val boardRank = 7 - screenRank // 0=rank1 ... 7=rank8 secara internal chesslib
        val fileChar = 'A' + screenFile
        val rankNumber = boardRank + 1
        return Square.fromValue("$fileChar$rankNumber")
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val size = MeasureSpec.getSize(widthMeasureSpec)
        setMeasuredDimension(size, size) // papan selalu persegi
    }
}
