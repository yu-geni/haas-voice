package io.github.haasvoice

import android.content.Context

enum class Engine(val label: String) {
    HAAS("Haas-ja（端末内・オフライン）"),
    STANDARD("標準（Androidの音声認識）"),
}

/** Haas-ja-v1.5 の書き起こし方。 */
enum class Mode(val tag: String, val label: String) {
    INTENDED("intended", "読みやすく（「えー」「あのー」や言い直しを除く）"),
    VERBATIM("verbatim", "言ったとおり（「えー」なども残す）"),
}

object Prefs {
    private const val FILE = "settings"
    private const val KEY_ENGINE = "engine"
    private const val KEY_KEEP_LOADED = "keep_model_loaded"
    private const val KEY_MODE = "mode"
    private const val KEY_WORDS = "words"

    fun engine(context: Context): Engine {
        val name = context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getString(KEY_ENGINE, null)
        return Engine.entries.firstOrNull { it.name == name } ?: Engine.HAAS
    }

    fun keepModelLoaded(context: Context): Boolean =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getBoolean(KEY_KEEP_LOADED, false)

    fun setKeepModelLoaded(context: Context, keep: Boolean) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putBoolean(KEY_KEEP_LOADED, keep).apply()
    }

    fun setEngine(context: Context, engine: Engine) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putString(KEY_ENGINE, engine.name).apply()
    }

    fun mode(context: Context): Mode {
        val name = context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getString(KEY_MODE, null)
        return Mode.entries.firstOrNull { it.name == name } ?: Mode.INTENDED
    }

    fun setMode(context: Context, mode: Mode) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putString(KEY_MODE, mode.name).apply()
    }

    /** カスタム語彙の入力欄の中身（1行に1語、「表記=読み」）。 */
    fun wordsText(context: Context): String =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getString(KEY_WORDS, "") ?: ""

    fun setWordsText(context: Context, text: String) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putString(KEY_WORDS, text).apply()
    }

    /** 「表記=読み1、読み2」の行だけを取り出す。 */
    fun words(context: Context): List<String> =
        wordsText(context).lines().map { it.trim() }.filter { it.contains('=') || it.contains('＝') }
}
