package io.github.haasvoice

import android.content.Context
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/** Haas-ja-v1.5 を端末内で実行する（haas-gguf, Q4_K）。 */
object Transcriber {
    const val SAMPLE_RATE = 16_000

    private const val THREADS = 4

    // キーを離した直後の語尾が切れないよう、末尾に少し無音を足す
    private const val TAIL_PADDING_SAMPLES = SAMPLE_RATE * 3 / 10

    // 使い終わってからモデルをメモリから外すまでの時間
    private const val IDLE_RELEASE_SECONDS = 60L

    private val lock = Any()
    private var handle = 0L
    private val releaser = Executors.newSingleThreadScheduledExecutor()
    private var pendingRelease: ScheduledFuture<*>? = null

    fun isLoaded(): Boolean = handle != 0L

    fun load(context: Context): Long = synchronized(lock) {
        cancelRelease()
        if (handle == 0L) {
            handle = HaasNative.nativeLoad(ModelManager.modelFile(context.applicationContext).absolutePath, THREADS)
        }
        handle
    }

    /** 設定で「常に読み込んでおく」になっていなければ、しばらく使われなかったときにモデルを解放する。 */
    fun scheduleIdleRelease(context: Context) = synchronized(lock) {
        cancelRelease()
        if (Prefs.keepModelLoaded(context)) return
        pendingRelease = releaser.schedule({ release() }, IDLE_RELEASE_SECONDS, TimeUnit.SECONDS)
    }

    fun release() = synchronized(lock) {
        cancelRelease()
        if (handle != 0L) HaasNative.nativeFree(handle)
        handle = 0L
    }

    private fun cancelRelease() {
        pendingRelease?.cancel(false)
        pendingRelease = null
    }

    fun transcribe(context: Context, samples: FloatArray): String {
        if (samples.isEmpty()) return ""
        val mode = Prefs.mode(context).tag
        val words = Prefs.words(context).toTypedArray()
        try {
            synchronized(lock) {
                val h = load(context)
                return HaasNative.nativeTranscribe(h, samples.copyOf(samples.size + TAIL_PADDING_SAMPLES), mode, words).trim()
            }
        } finally {
            // 失敗したときもモデルが残り続けないようにする
            scheduleIdleRelease(context)
        }
    }
}
