package com.caro.tratto

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * Più finestre di Tratto affiancate (schermo diviso, finestre pop-up): ogni finestra è un task suo
 * e la si riconosce dal suo taskId. Tutte vivono nello stesso processo, quindi qui si sa quale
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
        val intent = Intent(context, WindowActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_DOCUMENT or Intent.FLAG_ACTIVITY_MULTIPLE_TASK or Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT)
        if (notebookId != null) intent.putExtra(MainActivity.EXTRA_NOTEBOOK, notebookId)
        context.startActivity(intent)
    }
}

/** Finestra in più: la stessa app di [MainActivity], in un task tutto suo. */
class WindowActivity : MainActivity()
