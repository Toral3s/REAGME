package com.leitorpdf.mobile

import android.content.Context

// aqui ficam as configurações e a última página de cada PDF
class Prefs(context: Context) {
    private val sp = context.applicationContext.getSharedPreferences("leitor_pdf", Context.MODE_PRIVATE)

    var dark: Boolean
        get() = sp.getBoolean("dark", false)
        set(v) = sp.edit().putBoolean("dark", v).apply()

    var textMode: Boolean
        get() = sp.getBoolean("text_mode", false)
        set(v) = sp.edit().putBoolean("text_mode", v).apply()

    // aqui é o modo rolar (true) ou tocar (false)
    var scrollMode: Boolean
        get() = sp.getBoolean("scroll_mode", false)
        set(v) = sp.edit().putBoolean("scroll_mode", v).apply()

    var fontSp: Int
        get() = sp.getInt("font_sp", 20)
        set(v) = sp.edit().putInt("font_sp", v).apply()

    var rate: Float
        get() = sp.getFloat("rate", 1.0f)
        set(v) = sp.edit().putFloat("rate", v).apply()

    var voiceName: String?
        get() = sp.getString("voice", null)
        set(v) = sp.edit().putString("voice", v).apply()

    var autoAdvance: Boolean
        get() = sp.getBoolean("auto_advance", true)
        set(v) = sp.edit().putBoolean("auto_advance", v).apply()

    var lastUri: String?
        get() = sp.getString("last_uri", null)
        set(v) = sp.edit().putString("last_uri", v).apply()

    // aqui é a pasta que o usuário escolheu
    var storageTree: String?
        get() = sp.getString("storage_tree", null)
        set(v) = sp.edit().putString("storage_tree", v).apply()

    // aqui marca se já escolheu a pasta
    var setupDone: Boolean
        get() = sp.getBoolean("setup_done", false)
        set(v) = sp.edit().putBoolean("setup_done", v).apply()

    fun lastPage(uri: String): Int = sp.getInt("p_" + uri.hashCode(), 0)

    fun setLastPage(uri: String, page: Int) {
        sp.edit().putInt("p_" + uri.hashCode(), page).apply()
    }
}
