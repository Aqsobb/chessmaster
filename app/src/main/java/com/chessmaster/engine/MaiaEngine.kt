package com.chessmaster.engine

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.zip.GZIPInputStream

/**
 * Mengendalikan satu proses lc0 (Leela Chess Zero) dengan bobot jaring Maia untuk level
 * ELO tertentu. lc0 bicara protokol UCI biasa, jadi kelas ini sama sekali tidak butuh
 * JNI khusus Maia -- cukup pipe stdin/stdout seperti engine UCI lain.
 *
 * Catatan penting: Maia dilatih untuk MENIRU gaya manusia, bukan mencari langkah terkuat.
 * Karena itu engine ini dipanggil dengan nodes rendah / tanpa pencarian dalam
 * (lihat suggestMove) -- menaikkan depth/nodes akan merusak karakter "human-like"-nya.
 */
class MaiaEngine(private val context: Context) {

    private var process: Process? = null
    private var stdin: OutputStreamWriter? = null
    private var stdout: BufferedReader? = null
    private val pendingLines = ConcurrentLinkedQueue<String>()
    private var currentElo: Int = -1

    val isRunning: Boolean
        get() = process?.isAlive == true

    /** Mulai proses lc0 dan muat bobot Maia yang paling cocok dengan [requestedElo]. */
    suspend fun start(requestedElo: Int) = withContext(Dispatchers.IO) {
        stop()

        val weightInfo = EloWeights.nearest(requestedElo)
        val weightFile = ensureWeightFileExtracted(weightInfo.assetFileName)
        val binaryFile = ensureEngineBinaryExecutable()

        val builder = ProcessBuilder(
            binaryFile.absolutePath,
            "--weights=${weightFile.absolutePath}",
            "--backend=blas", // backend CPU paling portabel untuk HP kelas menengah
            "--threads=2"
        )
        builder.redirectErrorStream(true)
        process = builder.start()
        stdin = OutputStreamWriter(process!!.outputStream)
        stdout = BufferedReader(InputStreamReader(process!!.inputStream))
        currentElo = weightInfo.elo

        sendCommand("uci")
        waitForLine("uciok", timeoutMs = 5000)
        sendCommand("isready")
        waitForLine("readyok", timeoutMs = 5000)
    }

    /**
     * Minta Maia menyarankan satu langkah untuk posisi [fen] (plus riwayat opsional di UCI
     * "moves" format). nodeLimit kecil sengaja dipakai: Maia meniru intuisi manusia dalam
     * satu "pandangan sekilas", bukan pencarian dalam ala Stockfish.
     */
    suspend fun suggestMove(fen: String, nodeLimit: Int = 1): EngineSuggestion =
        withContext(Dispatchers.IO) {
            requireNotNull(process?.isAlive) { "Engine belum dijalankan. Panggil start() dulu." }

            sendCommand("position fen $fen")
            sendCommand("go nodes $nodeLimit")

            var bestMove: String? = null
            var scoreCp: Int? = null
            val deadline = System.currentTimeMillis() + 8000

            while (System.currentTimeMillis() < deadline) {
                val line = readLineBlocking(200) ?: continue
                if (line.startsWith("info") && line.contains("score cp")) {
                    scoreCp = line.substringAfter("score cp").trim()
                        .split(" ").first().toIntOrNull()
                }
                if (line.startsWith("bestmove")) {
                    bestMove = line.split(" ").getOrNull(1)
                    break
                }
            }

            EngineSuggestion(
                elo = currentElo,
                bestMoveUci = bestMove ?: throw IllegalStateException("Engine tidak membalas bestmove (timeout)"),
                approxCentipawn = scoreCp
            )
        }

    suspend fun stop() = withContext(Dispatchers.IO) {
        try {
            stdin?.let {
                it.write("quit\n")
                it.flush()
            }
        } catch (_: Exception) {
            // proses mungkin sudah mati, aman diabaikan
        }
        process?.destroy()
        process = null
        stdin = null
        stdout = null
        pendingLines.clear()
    }

    private fun sendCommand(cmd: String) {
        stdin?.write("$cmd\n")
        stdin?.flush()
    }

    private suspend fun waitForLine(expectedPrefix: String, timeoutMs: Long) {
        withTimeoutOrNull(timeoutMs) {
            while (true) {
                val line = readLineBlocking(50)
                if (line != null && line.startsWith(expectedPrefix)) return@withTimeoutOrNull
            }
        } ?: throw IllegalStateException("Timeout menunggu '$expectedPrefix' dari lc0")
    }

    private fun readLineBlocking(timeoutMs: Long): String? {
        val reader = stdout ?: return null
        if (!reader.ready()) {
            Thread.sleep(timeoutMs)
            if (!reader.ready()) return null
        }
        return reader.readLine()
    }

    /** lc0 binary dibundel di jniLibs per-ABI; cukup pastikan flag executable-nya nyala. */
    private fun ensureEngineBinaryExecutable(): File {
        val abi = android.os.Build.SUPPORTED_ABIS.first()
        val libDir = File(context.applicationInfo.nativeLibraryDir)
        val binary = File(libDir, "liblc0.so") // dinamai liblc0.so agar lolos aturan packaging native libs
        require(binary.exists()) {
            "Binary lc0 tidak ditemukan untuk ABI $abi di ${libDir.absolutePath}. " +
                "Taruh di app/src/main/jniLibs/$abi/liblc0.so (lihat README.md)."
        }
        binary.setExecutable(true)
        return binary
    }

    /** Bobot Maia disimpan sebagai asset .pb.gz, diekstrak sekali ke filesDir saat pertama dipakai. */
    private fun ensureWeightFileExtracted(assetFileName: String): File {
        val outFile = File(context.filesDir, "maia_weights/$assetFileName")
        if (outFile.exists() && outFile.length() > 0) return outFile
        outFile.parentFile?.mkdirs()

        context.assets.open("maia/$assetFileName").use { input ->
            outFile.outputStream().use { output ->
                input.copyTo(output)
            }
        }
        return outFile
    }
}

data class EngineSuggestion(
    val elo: Int,
    val bestMoveUci: String,
    val approxCentipawn: Int?
)
