package io.github.haasvoice

import android.content.Context
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean

/** Haas-ja-v1.5 の公式 GGUF 版（Q4_K）をダウンロード・管理する。 */
object ModelManager {
    // 公式リポジトリのコミットを固定し、SHA-256 で中身を確かめる
    private const val URL_STRING =
        "https://huggingface.co/third-intelligence/Haas-ja-v1.5-GGUF/resolve/" +
            "eee41edbda83f73f995d07d05a6e4444dbb32255/haas-ja-v1.5-q4_k.gguf"
    private const val FILE_NAME = "haas-ja-v1.5-q4_k.gguf"
    private const val SIZE = 360_813_344L
    private const val SHA256 = "fe234ae245c963b980c11db1a4f77bac202442d73224baa2846b5e2748f1a820"
    const val SIZE_LABEL = "約360MB"

    // v1.0（sherpa-onnx 用 ONNX 版）の置き場所。v1.5 に切り替えたら消して容量を空ける
    private const val OLD_DIR = "haas-ja-v1.0"

    fun dir(context: Context): File = File(context.filesDir, "haas-ja-v1.5")

    fun modelFile(context: Context): File = File(dir(context), FILE_NAME)

    fun isReady(context: Context): Boolean = modelFile(context).length() == SIZE

    /** v1.0 のモデルが残っていれば消す。 */
    fun deleteOldModel(context: Context) {
        File(context.filesDir, OLD_DIR).takeIf { it.exists() }?.deleteRecursively()
    }

    private val downloading = AtomicBoolean(false)
    val isDownloading: Boolean get() = downloading.get()

    /** ブロッキング。バックグラウンドスレッドから呼ぶこと。 */
    fun download(context: Context, onProgress: (String) -> Unit) {
        if (!downloading.compareAndSet(false, true)) throw IllegalStateException("すでにダウンロード中です")
        try {
            downloadFile(context, onProgress)
            deleteOldModel(context)
        } finally {
            downloading.set(false)
        }
    }

    private fun downloadFile(context: Context, onProgress: (String) -> Unit) {
        val target = modelFile(context)
        if (target.length() == SIZE) return
        val dir = dir(context).apply { mkdirs() }
        val part = File(dir, "$FILE_NAME.part")
        // 途中まで落としたファイルがあれば続きから受け取る
        var done = part.length().takeIf { it in 1 until SIZE } ?: 0L
        if (done == 0L) part.delete()
        val conn = openFollowingRedirects(URL_STRING, done)
        try {
            if (done > 0 && conn.responseCode != HttpURLConnection.HTTP_PARTIAL) {
                // 続きからに対応していなければ最初から
                done = 0L
                part.delete()
            }
            var lastReport = 0L
            conn.inputStream.use { input ->
                java.io.FileOutputStream(part, done > 0).use { output ->
                    val buf = ByteArray(1 shl 16)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        output.write(buf, 0, n)
                        done += n
                        if (done - lastReport > 2_000_000 || done == SIZE) {
                            lastReport = done
                            onProgress("ダウンロード中 ${done / 1_000_000}MB / ${SIZE / 1_000_000}MB（${done * 100 / SIZE}%）")
                        }
                    }
                }
            }
        } finally {
            conn.disconnect()
        }
        if (part.length() != SIZE) {
            throw IllegalStateException("ダウンロードが途中で切れました。もう一度押すと続きから再開します")
        }
        onProgress("ファイルを確認中…")
        if (sha256(part) != SHA256) {
            part.delete()
            throw IllegalStateException("ダウンロードしたファイルが壊れていました。もう一度お試しください")
        }
        if (!part.renameTo(target)) throw IllegalStateException("モデルを保存できませんでした")
        onProgress("ダウンロード完了")
    }

    private fun sha256(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(1 shl 16)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    private fun openFollowingRedirects(url: String, offset: Long): HttpURLConnection {
        var current = URL(url)
        repeat(5) {
            val conn = current.openConnection() as HttpURLConnection
            conn.instanceFollowRedirects = false
            conn.connectTimeout = 20_000
            conn.readTimeout = 60_000
            if (offset > 0) conn.setRequestProperty("Range", "bytes=$offset-")
            when (val code = conn.responseCode) {
                in 200..299 -> return conn
                in 300..399 -> {
                    val location = conn.getHeaderField("Location")
                    conn.disconnect()
                    current = URL(current, location)
                }
                else -> {
                    conn.disconnect()
                    throw IllegalStateException("HTTP $code: $current")
                }
            }
        }
        throw IllegalStateException("リダイレクトが多すぎます: $url")
    }
}
