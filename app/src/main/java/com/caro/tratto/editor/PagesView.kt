package com.caro.tratto.editor

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RenderNode
import android.view.View
import androidx.ink.rendering.android.canvas.CanvasStrokeRenderer
import com.caro.tratto.export.PageRenderer
import com.caro.tratto.model.NoteStroke
import com.caro.tratto.model.PageImage
import com.caro.tratto.model.NotebookDocument
import com.caro.tratto.model.PageLink
import com.caro.tratto.model.ToolKind
import android.graphics.RectF
import com.caro.tratto.data.PdfPages
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * Disegna le pagine e i tratti finiti.
 *
 * Ogni pagina è un RenderNode registrato alla scala corrente (senza traslazione):
 * - pan/fling: si cambia solo la traslazione, nessuna ri-registrazione → fluido;
 * - pinch: si riusa la registrazione scalata, poi a gesto finito si ri-registra
 *   alla nuova scala (vettoriale nitido, antialiasing corretto del renderer mesh di Ink);
 * - nuovo tratto / gomma: si ri-registra solo il gruppo di tratti toccato ([Chunk]): su una pagina
 *   piena (migliaia di tratti) ri-registrarla tutta a ogni tratto costava decine di ms e si sentiva.
 */
internal class PagesView(context: Context, private val vp: Viewport) : View(context) {

    var doc: NotebookDocument? = null
    /** true durante il pinch: non ri-registrare a ogni frame. */
    var zooming = false
    /** Tratti finiti disegnati come path riempiti (AA di Skia, identico al PDF) invece che come mesh. */
    var pathRendering = false
        set(value) {
            field = value
            renderGen++
            invalidateAllPages()
        }
    /** Cresce quando cambia il modo di disegnare i tratti: tutti i gruppi vanno ri-registrati. */
    private var renderGen = 0
    // collegamenti: cornice sottile con un velo grigio (si vedono senza coprire la scrittura) e un
    // bollino col colore della materia a cui portano
    private val dp = context.resources.displayMetrics.density
    private val linkFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val linkFrame = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.2f * dp
    }
    private val badgeFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val badgeRing = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.5f * dp
    }
    private val badgeArrow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.4f * dp
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = android.graphics.Color.WHITE
    }
    private val arrowPath = android.graphics.Path()
    private val linkRect = android.graphics.RectF()

    /** Colore (ARGB) della materia a cui porta il collegamento; null = grigio. */
    var linkColor: ((PageLink) -> Int)? = null
        set(value) {
            field = value
            invalidateAllPages()
        }

    private fun drawLinks(canvas: Canvas, d: NotebookDocument, page: Int, left: Float, top: Float, s: Float) {
        val links = d.pages[page].links
        if (links.isEmpty()) return
        val dark = d.style.darkPaper
        linkFill.color = if (dark) 0x26FFFFFF else 0x1F5A6475
        linkFrame.color = if (dark) 0x8CFFFFFF.toInt() else 0x8C5A6475.toInt()
        badgeRing.color = d.style.paperArgb
        val pad = 2f * dp
        for (l in links) {
            linkRect.set(left + l.x * s - pad, top + l.y * s - pad, left + (l.x + l.w) * s + pad, top + (l.y + l.h) * s + pad)
            val r = minOf(7f * dp, linkRect.height() / 2f)
            canvas.drawRoundRect(linkRect, r, r, linkFill)
            canvas.drawRoundRect(linkRect, r, r, linkFrame)
            // bollino sull'angolo in alto a destra, con la freccina ↗
            val br = minOf(7f * dp, maxOf(4f * dp, linkRect.height() * 0.42f))
            val cx = linkRect.right
            val cy = linkRect.top
            badgeFill.color = linkColor?.invoke(l) ?: 0xFF9AA4AE.toInt()
            canvas.drawCircle(cx, cy, br, badgeFill)
            canvas.drawCircle(cx, cy, br, badgeRing)
            val a = br * 0.38f
            arrowPath.reset()
            arrowPath.moveTo(cx - a, cy + a)
            arrowPath.lineTo(cx + a, cy - a)
            arrowPath.moveTo(cx - a * 0.15f, cy - a)
            arrowPath.lineTo(cx + a, cy - a)
            arrowPath.lineTo(cx + a, cy + a * 0.15f)
            canvas.drawPath(arrowPath, badgeArrow)
        }
    }

    private val fillPath = android.graphics.Path()
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }

    private fun drawStroke(c: Canvas, ns: NoteStroke, m: Matrix) {
        // l'evidenziatore sempre come path: solo così si può fondere col foglio in "moltiplica"
        if (!pathRendering && ns.tool != ToolKind.HIGHLIGHTER) {
            renderer.draw(c, ns.stroke, m)
            return
        }
        com.caro.tratto.export.PageRenderer.fillStroke(c, ns, fillPath, fillPaint)
    }

    private val renderer = CanvasStrokeRenderer.create()
    private val nodes = ArrayList<PageNode>()
    private val strokeMatrix = Matrix()

    // Selezione del lasso: esclusa dalla pagina e disegnata a parte con la trasformazione live.
    private var selPage = -1
    private var selList: List<NoteStroke> = emptyList()
    private var selSet: Set<NoteStroke> = emptySet()
    private var selImages: List<PageImage> = emptyList()
    private var selImageSet: Set<PageImage> = emptySet()

    /** Pagine del PDF importato (quaderni nati da un PDF); null = nessun PDF. */
    var pdfPages: com.caro.tratto.data.PdfPages? = null

    /** Bitmap delle immagini del quaderno (null = non disegnarle). */
    var imageProvider: ((String) -> android.graphics.Bitmap?)? = null
    private val selMatrix = Matrix()      // punti pagina → punti pagina
    private val selDraw = Matrix()

    fun setSelection(page: Int, strokes: List<NoteStroke>, images: List<PageImage> = emptyList()) {
        if (selPage >= 0) nodes.getOrNull(selPage)?.dirty = true
        selPage = page
        selList = strokes
        selSet = strokes.toIdentitySet()
        selImages = images
        selImageSet = images.toIdentitySet()
        selMatrix.reset()
        if (page >= 0) nodes.getOrNull(page)?.dirty = true
        invalidate()
    }

    fun setSelectionTransform(t: SelectionTransform) {
        selMatrix.setScale(t.k, t.k, t.ax, t.ay)
        selMatrix.postTranslate(t.dx, t.dy)
        invalidate()
    }

    private val shadowPaint = Paint().apply { color = 0x1A000000 }
    private val deskColor = Color.rgb(0xE6, 0xE9, 0xEE)

    /**
     * Due strati per pagina: [bg] = foglio o pagina del PDF, [node] = foto e inchiostro. In mezzo
     * può andare il ritaglio nitido del PDF (zoom forte) senza ri-registrare l'inchiostro.
     */
    private class PageNode {
        val bg = RenderNode("page-bg")
        val node = RenderNode("page")
        var recordedScale = 0f
        var dirty = true
        var bgDirty = true
        // inchiostro a gruppi: evidenziatore (sotto) e il resto, ognuno nell'ordine della pagina
        val hi = ArrayList<Chunk>()
        val ink = ArrayList<Chunk>()

        fun discard() {
            bg.discardDisplayList()
            node.discardDisplayList()
            hi.forEach { it.node.discardDisplayList() }
            ink.forEach { it.node.discardDisplayList() }
            hi.clear()
            ink.clear()
        }
    }

    /**
     * Gruppo di tratti consecutivi registrato in un suo RenderNode. Un tratto nuovo va nel gruppo
     * in fondo (si apre un gruppo nuovo quando è pieno), uno cancellato tocca solo il suo gruppo:
     * si ri-registrano solo i gruppi la cui lista di tratti è cambiata.
     */
    private class Chunk {
        val node = RenderNode("ink")
        var strokes: List<NoteStroke> = emptyList()
        var scale = 0f
        var w = 0
        var h = 0
        var gen = -1
        var layered = false
        /** Ha tratti con un contorno: si disegna (se no il nodo resta vuoto). */
        var drawable = false
        // riquadro del gruppo nella pagina (pixel alla scala registrata), per saltarlo fuori schermo
        var left = 0
        var top = 0
        var right = 0
        var bottom = 0
    }

    fun invalidatePage(index: Int) {
        nodes.getOrNull(index)?.dirty = true
        invalidate()
    }

    /** È arrivata una resa migliore della pagina del PDF: basta ri-registrare il fondo. */
    private fun invalidatePageBackground(index: Int) {
        nodes.getOrNull(index)?.bgDirty = true
        invalidate()
    }

    fun invalidateAllPages() {
        nodes.forEach { it.dirty = true; it.bgDirty = true }
        details.clear()   // gli indici delle pagine possono essere cambiati
        detailKey = ""
        invalidate()
    }

    private fun syncNodes(count: Int) {
        while (nodes.size < count) nodes.add(PageNode())
        while (nodes.size > count) nodes.removeAt(nodes.size - 1).discard()
    }

    // ---- ritagli nitidi del PDF (zoom forte) ----

    /** Zona [rect] (coordinate pagina) della pagina [page] resa alla risoluzione dello schermo. */
    private class Detail(val page: Int, val rect: RectF, val bitmap: android.graphics.Bitmap)

    private val details = ArrayList<Detail>()
    private var detailKey = ""
    private val detailPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val detailDst = RectF()
    private val requestDetails = Runnable { requestDetails() }

    private fun viewKey() = "${vp.offsetX.toInt()}:${vp.offsetY.toInt()}:${vp.scale}:$width:$height"

    /**
     * Pagine del PDF ingrandite oltre la resa a pagina intera: si rende la sola parte visibile alla
     * risoluzione esatta. Parte a viewport ferma (pan/zoom finiti), il ritaglio vecchio resta finché
     * arriva il nuovo (è in coordinate pagina: segue pan e zoom).
     */
    private fun requestDetails() {
        val d = doc ?: return
        val pdf = pdfPages ?: return
        detailKey = viewKey()
        val s = vp.scale
        val batch = pdf.newRegionBatch()
        val needed = HashSet<Int>()
        for (i in d.pages.indices) {
            val pdfPage = d.pages[i].pdfPage
            if (pdfPage < 0) continue
            val top = vp.offsetY + vp.pageTop(i) * s
            if (top > height || top + vp.pageH * s < 0) continue
            val base = pdf.peek(pdfPage) ?: continue
            val fit = PdfPages.fitRect(base.widthPt, base.heightPt, vp.pageW, vp.pageH, RectF())
            if (fit.width() * s <= base.bitmap.width * 1.15f) continue   // la resa intera basta
            val vis = RectF(-vp.offsetX / s, -top / s, (width - vp.offsetX) / s, (height - top) / s)
            if (!vis.intersect(fit)) continue
            val outW = (vis.width() * s).roundToInt()
            val outH = (vis.height() * s).roundToInt()
            if (outW < 8 || outH < 8) continue
            needed.add(i)
            val k = fit.width() / base.widthPt
            val pdfRect = RectF((vis.left - fit.left) / k, (vis.top - fit.top) / k, (vis.right - fit.left) / k, (vis.bottom - fit.top) / k)
            pdf.renderRegionAsync(batch, pdfPage, pdfRect, outW, outH) { bmp ->
                if (doc !== d) return@renderRegionAsync
                details.removeAll { it.page == i }
                details.add(Detail(i, vis, bmp))
                invalidate()
            }
        }
        if (details.removeAll { it.page !in needed }) invalidate()
    }

    private fun drawDetails(canvas: Canvas, page: Int, s: Float) {
        for (det in details) {
            if (det.page != page) continue
            detailDst.set(det.rect.left * s, det.rect.top * s, det.rect.right * s, det.rect.bottom * s)
            canvas.drawBitmap(det.bitmap, null, detailDst, detailPaint)
        }
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(deskColor)
        val d = doc ?: return
        syncNodes(d.pages.size)
        val s = vp.scale
        val pageWpx = vp.pageW * s
        val pageHpx = vp.pageH * s
        for (i in d.pages.indices) {
            val top = vp.offsetY + vp.pageTop(i) * s
            val pn = nodes[i]
            if (top > height || top + pageHpx < 0) {
                // Fuori schermo: libera la display list delle pagine lontane.
                if (top > height * 3 || top + pageHpx < -height * 2f) {
                    pn.discard()
                    pn.dirty = true
                }
                continue
            }
            if (pn.dirty || !pn.node.hasDisplayList() || !pn.bg.hasDisplayList() || (!zooming && pn.recordedScale != s)) {
                record(d, i, pn, if (zooming && pn.recordedScale > 0f) pn.recordedScale else s)
            } else if (pn.bgDirty) {
                recordBackground(d, i, pn, pn.recordedScale)
            }
            val left = vp.offsetX
            canvas.drawRect(left + 2f, top + 3f, left + pageWpx + 2f, top + pageHpx + 3f, shadowPaint)
            canvas.save()
            canvas.translate(left, top)
            canvas.clipRect(0f, 0f, pageWpx, pageHpx)
            val k = s / pn.recordedScale
            canvas.save()
            if (k != 1f) canvas.scale(k, k)
            canvas.drawRenderNode(pn.bg)
            canvas.restore()
            if (details.isNotEmpty()) drawDetails(canvas, i, s)
            if (k != 1f) canvas.scale(k, k)
            canvas.drawRenderNode(pn.node)   // foto
            // gruppi di tratti: solo quelli sullo schermo (con un margine). Quelli non disegnati
            // liberano la loro immagine sulla scheda grafica: la memoria resta quella dello schermo.
            val margin = height * 0.25f
            val visL = (-margin - left) / k
            val visR = (width + margin - left) / k
            val visT = (-margin - top) / k
            val visB = (height + margin - top) / k
            for (ch in pn.hi) drawChunk(canvas, ch, visL, visR, visT, visB)
            for (ch in pn.ink) drawChunk(canvas, ch, visL, visR, visT, visB)
            canvas.restore()
            drawLinks(canvas, d, i, left, top, s)
        }
        // la selezione sopra tutte le pagine: trascinata sulla pagina dopo resta visibile
        if (selPage in d.pages.indices && (selList.isNotEmpty() || selImages.isNotEmpty())) {
            drawSelection(canvas, vp.offsetX, vp.offsetY + vp.pageTop(selPage) * s, s)
        }
        if (pdfPages != null && !zooming && viewKey() != detailKey) {
            // a viewport ferma per un attimo (fine pan/zoom) si chiedono i ritagli nitidi
            removeCallbacks(requestDetails)
            postDelayed(requestDetails, 140)
        }
    }

    /**
     * Un gruppo di tratti, se è dentro la zona visibile. Android butta la registrazione dei nodi che
     * per un po' non si disegnano (pagina o gruppo fuori schermo): qui si rifà prima di disegnarlo,
     * altrimenti tornando su una pagina restavano foglio e foto senza scritte.
     */
    private fun drawChunk(canvas: Canvas, ch: Chunk, visL: Float, visR: Float, visT: Float, visB: Float) {
        if (!ch.drawable) return
        if (ch.right <= visL || ch.left >= visR || ch.bottom <= visT || ch.top >= visB) return
        if (!ch.node.hasDisplayList()) recordChunk(ch)
        if (ch.node.hasDisplayList()) canvas.drawRenderNode(ch.node)
    }

    /** Tratti selezionati, sopra la pagina, con la trasformazione corrente (pochi tratti: diretto). */
    private fun drawSelection(canvas: Canvas, left: Float, top: Float, s: Float) {
        canvas.save()
        canvas.translate(left, top)
        canvas.scale(s, s)
        canvas.concat(selMatrix)
        selDraw.set(selMatrix)
        selDraw.postScale(s, s)
        imageProvider?.let { p -> PageRenderer.drawImages(canvas, selImages) { p(it.file) } }
        for (ns in selList) if (ns.tool == ToolKind.HIGHLIGHTER) drawStroke(canvas, ns, selDraw)
        for (ns in selList) if (ns.tool != ToolKind.HIGHLIGHTER) drawStroke(canvas, ns, selDraw)
        canvas.restore()
    }

    /**
     * Fondo della pagina. La pagina del PDF intera si chiede al massimo un po' più larga dello
     * schermo: oltre ci pensano i ritagli nitidi (una pagina intera al 400% sarebbe enorme).
     */
    private fun recordBackground(d: NotebookDocument, index: Int, pn: PageNode, s: Float) {
        val bg = pn.bg
        bg.setPosition(0, 0, ceil(vp.pageW * s).toInt(), ceil(vp.pageH * s).toInt())
        bg.clipToBounds = true
        val c = bg.beginRecording()
        try {
            c.scale(s, s)
            val pdfProvider = pdfPages
            val baseWidth = minOf(ceil(vp.pageW * s).toInt(), (maxOf(width, 600) * 1.25f).toInt())
            PageRenderer.drawBackground(c, d, index, 0f, pdfProvider?.let { p ->
                { pdfPage: Int -> p.get(pdfPage, baseWidth) { invalidatePageBackground(index) } }
            })
        } finally {
            bg.endRecording()
        }
        pn.bgDirty = false
    }

    private fun record(d: NotebookDocument, index: Int, pn: PageNode, s: Float) {
        val t0 = android.os.SystemClock.elapsedRealtimeNanos()
        // il fondo non dipende dai tratti: si rifà solo se è cambiato lui o la scala
        if (pn.bgDirty || pn.recordedScale != s || !pn.bg.hasDisplayList()) recordBackground(d, index, pn, s)
        val w = ceil(vp.pageW * s).toInt()
        val h = ceil(vp.pageH * s).toInt()
        // Evidenziatore sotto, poi il resto (stesso ordine di PDF e PNG); la selezione è disegnata a parte.
        val strokes = d.pages[index].strokes
        val skip = if (index == selPage) selSet else emptySet()
        val his = ArrayList<NoteStroke>()
        val inks = ArrayList<NoteStroke>(strokes.size)
        for (ns in strokes) if (ns !in skip) (if (ns.tool == ToolKind.HIGHLIGHTER) his else inks).add(ns)
        var redone = 0
        val gh = groupStrokes(his, pn.hi)
        val gi = groupStrokes(inks, pn.ink)
        redone += updateChunks(pn.hi, gh, s, w, h, layered = false)
        redone += updateChunks(pn.ink, gi, s, w, h, layered = true)
        val node = pn.node
        node.setPosition(0, 0, w, h)
        node.clipToBounds = true
        val c = node.beginRecording()
        try {
            imageProvider?.let { provider ->
                c.save()
                c.scale(s, s)
                val imgs = d.pages[index].images
                PageRenderer.drawImages(c, if (index == selPage) imgs.filter { it !in selImageSet } else imgs) { provider(it.file) }
                c.restore()
            }
        } finally {
            node.endRecording()
        }
        pn.recordedScale = s
        pn.dirty = false
        val ms = (android.os.SystemClock.elapsedRealtimeNanos() - t0) / 1_000_000
        if (ms >= 16) android.util.Log.i("Tratto", "pagina ${index + 1} ridisegnata: ${strokes.size} tratti, $redone gruppi rifatti, $ms ms")
    }

    /**
     * Divide [list] (tratti nell'ordine della pagina) nei gruppi di [chunks]: ogni tratto resta nel
     * suo gruppo ([NoteStroke.renderGroup]), quelli nuovi vanno nel gruppo del tratto prima (in fondo:
     * in un gruppo nuovo quando l'ultimo è pieno). I numeri dei gruppi non scendono mai lungo la
     * pagina, quindi l'ordine di disegno resta quello della pagina.
     */
    private fun groupStrokes(list: List<NoteStroke>, chunks: ArrayList<Chunk>): List<List<NoteStroke>> {
        val members = ArrayList<ArrayList<NoteStroke>>(chunks.size + 1)
        repeat(chunks.size) { members.add(ArrayList(CHUNK)) }
        var cur = 0
        for (ns in list) {
            val known = ns.renderGroup
            val g = if (known >= cur && known < chunks.size) {
                known
            } else {
                // nuovo, spostato o di un'altra pagina: nel gruppo corrente, o in uno nuovo se ancora
                // non ce ne sono o se quello corrente è l'ultimo ed è pieno
                if (cur >= chunks.size || (cur == chunks.size - 1 && members[cur].size >= CHUNK)) {
                    chunks.add(Chunk())
                    members.add(ArrayList(CHUNK))
                    chunks.size - 1
                } else {
                    cur
                }
            }
            ns.renderGroup = g
            members[g].add(ns)
            cur = g
        }
        return members
    }

    /**
     * Ri-registra i gruppi cambiati (tratti, scala, misura, modo di disegno); ritorna quanti.
     *
     * Ogni gruppo è grande quanto i suoi tratti. Con [layered] (inchiostro) diventa un'immagine già
     * pronta sulla scheda grafica, rifatta solo quando il gruppo cambia: scorrere o passare con la
     * penna sopra una pagina piena costa come su una pagina vuota, invece di ridisegnare migliaia di
     * tratti a ogni fotogramma. L'evidenziatore no: deve fondersi in "moltiplica" col foglio sotto.
     */
    private fun updateChunks(chunks: List<Chunk>, members: List<List<NoteStroke>>, s: Float, w: Int, h: Int, layered: Boolean): Int {
        var redone = 0
        for (k in chunks.indices) {
            val ch = chunks[k]
            val m = members[k]
            val same = ch.scale == s && ch.w == w && ch.h == h && ch.gen == renderGen && ch.layered == layered && sameStrokes(ch.strokes, m)
            // stesso gruppo e registrazione ancora lì: niente da fare
            if (same && (!ch.drawable || ch.node.hasDisplayList())) continue
            ch.strokes = m
            ch.scale = s
            ch.w = w
            ch.h = h
            ch.gen = renderGen
            ch.layered = layered
            redone++
            recordChunk(ch)
        }
        return redone
    }

    /** Registra il gruppo [ch] (tratti, scala e misura già dentro) nel suo nodo, grande quanto i tratti. */
    private fun recordChunk(ch: Chunk) {
        val m = ch.strokes
        val s = ch.scale
        val w = ch.w
        val h = ch.h
        ch.drawable = false
        if (m.isEmpty()) {
            ch.node.discardDisplayList()
            return
        }
        // riquadro dei tratti in pixel (più un margine per l'antialiasing), dentro il foglio
        var minX = Float.MAX_VALUE
        var minY = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE
        var maxY = -Float.MAX_VALUE
        for (ns in m) {
            val b = ns.stroke.shape.computeBoundingBox() ?: continue
            if (b.xMin < minX) minX = b.xMin
            if (b.yMin < minY) minY = b.yMin
            if (b.xMax > maxX) maxX = b.xMax
            if (b.yMax > maxY) maxY = b.yMax
        }
        if (minX > maxX) {
            ch.node.discardDisplayList()
            return
        }
        val left = (floor(minX * s).toInt() - BOUNDS_PAD).coerceIn(0, w)
        val top = (floor(minY * s).toInt() - BOUNDS_PAD).coerceIn(0, h)
        val right = (ceil(maxX * s).toInt() + BOUNDS_PAD).coerceIn(left + 1, maxOf(w, left + 1))
        val bottom = (ceil(maxY * s).toInt() + BOUNDS_PAD).coerceIn(top + 1, maxOf(h, top + 1))
        ch.node.setPosition(left, top, right, bottom)
        ch.node.clipToBounds = true
        ch.left = left
        ch.top = top
        ch.right = right
        ch.bottom = bottom
        val bw = right - left
        val bh = bottom - top
        // immagine solo se di misura ragionevole: con lo zoom forte si disegna diretto come prima
        ch.node.setUseCompositingLayer(ch.layered && bw <= LAYER_MAX_SIDE && bh <= LAYER_MAX_SIDE && bw.toLong() * bh <= LAYER_MAX_PIXELS, null)
        val c = ch.node.beginRecording()
        try {
            // Il canvas va portato in coordinate pagina: CanvasStrokeRenderer NON applica
            // strokeToScreenTransform al canvas, la usa solo per l'antialiasing.
            c.translate(-left.toFloat(), -top.toFloat())
            c.scale(s, s)
            strokeMatrix.setScale(s, s)
            for (ns in m) drawStroke(c, ns, strokeMatrix)
        } finally {
            ch.node.endRecording()
        }
        ch.drawable = true
    }

    private fun sameStrokes(a: List<NoteStroke>, b: List<NoteStroke>): Boolean {
        if (a.size != b.size) return false
        for (i in a.indices) if (a[i] !== b[i]) return false
        return true
    }

    private companion object {
        /** Tratti per gruppo: un tratto nuovo ri-registra al più questi (~1 ms), non la pagina intera. */
        const val CHUNK = 120
        /** Margine (px) attorno ai tratti di un gruppo: l'antialiasing esce un po' dal contorno. */
        const val BOUNDS_PAD = 3
        /** Oltre questa misura un gruppo si disegna diretto (zoom forte): niente immagini enormi. */
        const val LAYER_MAX_SIDE = 4096
        const val LAYER_MAX_PIXELS = 6L * 1024 * 1024
    }
}
