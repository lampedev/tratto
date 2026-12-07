package com.caro.tratto

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.drawable.Icon
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * Più finestre di Tratto affiancate (schermo diviso, finestre pop-up): ogni finestra è un task suo
 * e la si riconosce dal suo taskId. Si aprono dal sistema (Tratto scelto due volte nello schermo
 * diviso: MainActivity è singleInstancePerTask), dalla scorciatoia "Nuova finestra" o da "Apri accanto". Tutte vivono nello stesso processo, quindi qui si sa quale
 * quaderno è aperto dove: lo stesso quaderno in due finestre si sovrascriverebbe a ogni salvataggio.
 */
internal object Windows {
    /** quaderno aperto → finestra (taskId) che lo tiene aperto */
    private val open = ConcurrentHashMap<String, Int>()
    private val live = AtomicInteger(0)

    /** Finestre di Tratto aperte adesso (1 = solo quella principale). */
    val count: Int get() = live.get()

    fun created() { live.incrementAndGet() }
    fun destroyed() { live.decrementAndGet() }

    fun claim(notebookId: String, window: Int) { open[notebookId] = window }
    fun release(notebookId: String, window: Int) { open.remove(notebookId, window) }

    /** Il quaderno è aperto in una finestra diversa da [window]. */
    fun isOpenElsewhere(notebookId: String, window: Int): Boolean = open[notebookId].let { it != null && it != window }

    fun isOpenElsewhere(notebookId: String, context: Context): Boolean = isOpenElsewhere(notebookId, windowOf(context))

    /** La finestra (taskId) della schermata che usa questo context. */
    fun windowOf(context: Context): Int {
        var c: Context? = context
        while (c is ContextWrapper) {
            if (c is Activity) return c.taskId
            c = c.baseContext
        }
        return -1
    }

    /**
     * Apre una nuova finestra accanto a questa (schermo diviso): con [notebookId] su quel quaderno,
     * altrimenti sulla libreria, da cui scegliere cosa aprire.
     */
    fun openNew(context: Context, notebookId: String? = null) {
        val intent = newWindowIntent(context)
        if (notebookId != null) intent.putExtra(MainActivity.EXTRA_NOTEBOOK, notebookId)
        context.startActivity(intent)
    }

    private fun newWindowIntent(context: Context): Intent =
        Intent(context, WindowActivity::class.java)
            .setAction(ACTION_NEW_WINDOW)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_DOCUMENT or Intent.FLAG_ACTIVITY_MULTIPLE_TASK or Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT)

    /**
     * Scorciatoia "Nuova finestra" sull'icona di Tratto (tenendola premuta: schermata Home, cassetto
     * delle app, barra delle app): apre un'altra finestra anche se lo schermo diviso del sistema non
     * propone Tratto due volte. Dinamica, perché le scorciatoie statiche aggiungono CLEAR_TASK.
     */
    fun publishShortcut(context: Context) {
        val manager = context.getSystemService(ShortcutManager::class.java) ?: return
        runCatching {
            if (manager.dynamicShortcuts.any { it.id == SHORTCUT_ID && it.shortLabel?.toString() == SHORTCUT_LABEL }) return
            val shortcut = ShortcutInfo.Builder(context, SHORTCUT_ID)
                .setShortLabel(SHORTCUT_LABEL)
                .setLongLabel("Apri Tratto in un'altra finestra")
                .setIcon(Icon.createWithResource(context, R.drawable.ic_shortcut_window))
                .setIntent(newWindowIntent(context))
                .build()
            manager.dynamicShortcuts = listOf(shortcut)
        }
    }

    private const val ACTION_NEW_WINDOW = "com.caro.tratto.NEW_WINDOW"
    private const val SHORTCUT_ID = "new_window"
    private const val SHORTCUT_LABEL = "Nuova finestra"
}

/** Finestra in più: la stessa app di [MainActivity], in un task tutto suo. */
class WindowActivity : MainActivity()
