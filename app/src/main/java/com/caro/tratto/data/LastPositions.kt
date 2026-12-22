package com.caro.tratto.data

import android.content.Context

/**
 * Dove si era rimasti in ogni quaderno: aprendolo si torna lì. A parte dai recenti, che si possono
 * svuotare e tengono solo gli ultimi quaderni.
 */
class LastPositions(context: Context) {

    /**
     * [page] = pagina al centro dello schermo; [top] = bordo alto della vista rispetto all'inizio di
     * quella pagina (punti, negativo se si vede anche la fine della precedente). Il solo numero non
     * basta: con pagine più corte di mezzo schermo riaprire slitterebbe ogni volta di una pagina.
     */
    class Position(val page: Int, val top: Float)

    private val prefs = context.getSharedPreferences("last_positions", Context.MODE_PRIVATE)

    fun get(notebookId: String): Position? {
        val parts = prefs.getString(notebookId, null)?.split('|') ?: return null
        val page = parts.getOrNull(0)?.toIntOrNull() ?: return null
        return Position(page, parts.getOrNull(1)?.toFloatOrNull() ?: Float.NaN)
    }

    fun set(notebookId: String, position: Position) =
        prefs.edit().putString(notebookId, "${position.page}|${position.top}").apply()

    fun remove(notebookId: String) = prefs.edit().remove(notebookId).apply()
}
