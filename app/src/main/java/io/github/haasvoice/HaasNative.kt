package io.github.haasvoice

/** haas-gguf（Haas-ja の公式 C++ 実装）を JNI で呼ぶ。 */
internal object HaasNative {
    init {
        System.loadLibrary("haasjni")
    }

    /** GGUF モデルを読み込み、ハンドルを返す。失敗すると RuntimeException。 */
    @JvmStatic external fun nativeLoad(path: String, threads: Int): Long

    @JvmStatic external fun nativeFree(handle: Long)

    /**
     * 16kHz モノラルの音声を文字起こしする。30秒を超える音声は静かな所で区切って続けて認識する。
     * mode は "verbatim"（言ったとおり）/ "intended"（えー・あのー等を除く）。words はカスタム語彙（"表記=読み1、読み2"）。
     */
    @JvmStatic external fun nativeTranscribe(handle: Long, samples: FloatArray, mode: String, words: Array<String>): String
}
