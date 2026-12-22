package com.caro.tratto.data

import android.content.Context
import android.graphics.Bitmap
import com.caro.tratto.export.PageRenderer
import com.caro.tratto.model.NotebookDocument
import com.caro.tratto.model.NotebookMeta
import com.caro.tratto.model.Folder
import com.caro.tratto.model.LineSpacing
import com.caro.tratto.model.PageBackground
import com.caro.tratto.model.PageFormat
import com.caro.tratto.model.PageLink
import com.caro.tratto.model.PageModel
import com.caro.tratto.model.PageStyle
import com.caro.tratto.model.PaperColor
import com.caro.tratto.model.Tag
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Quaderni su disco: filesDir/notebooks/<id>/{meta.json, strokes.bin, strokes.bak}.
 * strokes.bin conserva gli input grezzi della penna (x, y, tempo, pressione, tilt) con la
 * serializzazione ufficiale di Ink: la geometria si rigenera identica a ogni caricamento.
 */
class NotebookRepository(context: Context) {

    private val root = File(context.filesDir, "notebooks").apply { mkdirs() }
    private val lastPositions = LastPositions(context)

    private fun lockFor(id: String) = locks.getOrPut(id) { Any() }
    private fun dirOf(id: String) = File(root, id)

    fun list(): List<NotebookMeta> =
        root.listFiles { f -> f.isDirectory }
            ?.mapNotNull { dir -> runCatching { readMeta(dir) }.getOrNull() }
            ?.sortedByDescending { it.updatedAt }
            ?: emptyList()

    fun create(title: String, format: PageFormat, style: PageStyle, folderId: String? = null, favorite: Boolean = false): NotebookMeta {
        val now = System.currentTimeMillis()
        val meta = NotebookMeta(
            id = UUID.randomUUID().toString(),
            title = title.ifBlank { "Senza titolo" },
            format = format,
            style = style,
            createdAt = now,
            updatedAt = now,
            pageCount = 1,
            folderId = folderId,
            favorite = favorite,
        )
        val dir = dirOf(meta.id).apply { mkdirs() }
        synchronized(lockFor(meta.id)) {
            val pages = listOf(PageModel())
            atomicWrite(File(dir, STROKES)) { StrokesFile.write(it, pages) }
            writeMeta(dir, meta)
            writeThumbnail(dir, NotebookDocument(meta, pages.toMutableList()))
        }
        return meta
    }

    /** PDF importato del quaderno (esiste solo per i quaderni nati da un PDF). */
    fun pdfFile(id: String): File = File(dirOf(id), SOURCE_PDF)

    /**
     * Nuovo quaderno da un PDF (anche un libro scansionato): il file si copia nella cartella del
     * quaderno e ogni pagina del PDF diventa una pagina su cui scrivere. Il formato del quaderno è
     * la misura della prima pagina; le pagine di misura diversa si adattano dentro, centrate.
     * Lancia IOException con il motivo in italiano.
     */
    fun importPdf(context: Context, uri: android.net.Uri, folderId: String?, onProgress: (Float) -> Unit = {}): NotebookMeta {
        val id = UUID.randomUUID().toString()
        val dir = dirOf(id).apply { mkdirs() }
        try {
            val pdf = File(dir, SOURCE_PDF)
            val total = runCatching { context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } }.getOrNull() ?: -1L
            val input = context.contentResolver.openInputStream(uri) ?: throw IOException("file non leggibile")
            input.use {
                FileOutputStream(pdf).use { out ->
                    val buf = ByteArray(1 shl 16)
                    var done = 0L
                    while (true) {
                        val n = it.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n
                        if (total > 0) onProgress((done.toFloat() / total).coerceAtMost(1f))
                    }
                    out.fd.sync()
                }
            }
            val (count, w, h) = try {
                PdfPages.inspect(pdf)
            } catch (e: SecurityException) {
                throw IOException("il PDF è protetto da password")
            } catch (e: Exception) {
                throw IOException("non è un PDF leggibile")
            }
            val now = System.currentTimeMillis()
            val meta = NotebookMeta(
                id = id,
                title = displayName(context, uri)?.replace(Regex("\\.pdf$", RegexOption.IGNORE_CASE), "")?.ifBlank { null } ?: "PDF",
                format = PageFormat.pdf(Math.round(w), Math.round(h)),
                style = PageStyle(background = PageBackground.LINES),
                createdAt = now,
                updatedAt = now,
                pageCount = count,
                folderId = folderId,
                fromPdf = true,
            )
            synchronized(lockFor(id)) {
                val pages = (0 until count).mapTo(ArrayList(count)) { PageModel(pdfPage = it) }
                atomicWrite(File(dir, STROKES)) { StrokesFile.write(it, pages) }
                writeMeta(dir, meta)
                writeThumbnail(dir, NotebookDocument(meta, pages))
            }
            return meta
        } catch (e: Exception) {
            dir.deleteRecursively()
            throw if (e is IOException) e else IOException(e.message ?: e.javaClass.simpleName, e)
        }
    }

    // note di Samsung Notes già importate: "creazione|modifica|titolo" → id del quaderno
    private val samsungIndexFile = File(root.parentFile, "samsung_imports.json")

    private fun readSamsungIndex(): JSONObject =
        runCatching { JSONObject(samsungIndexFile.readText()) }.getOrElse { JSONObject() }

    /**
     * Esito di un file importato: il quaderno e, per Samsung Notes, cosa è rimasto fuori.
     * [duplicate] = la stessa nota (stesse date e titolo) era già stata importata: [meta] è quel quaderno.
     */
    class Imported(val meta: NotebookMeta, val samsung: Boolean, val typedText: Boolean = false, val skipped: Int = 0, val duplicate: Boolean = false)

    /**
     * Importa un file condiviso o scelto: PDF o quaderno di Samsung Notes (.sdocx), riconosciuti dal
     * contenuto e non dal nome. Lancia IOException con il motivo in italiano.
     */
    fun importFile(context: Context, uri: android.net.Uri, folderId: String?, onProgress: (Float) -> Unit = {}): Imported {
        // lavoro lungo e pesante: priorità bassa, così l'interfaccia resta fluida anche con tanti file
        val tid = android.os.Process.myTid()
        val priority = android.os.Process.getThreadPriority(tid)
        android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND)
        try {
            return importFileNow(context, uri, folderId, onProgress)
        } finally {
            android.os.Process.setThreadPriority(priority)
        }
    }

    private fun importFileNow(context: Context, uri: android.net.Uri, folderId: String?, onProgress: (Float) -> Unit): Imported {
        val head = ByteArray(4)
        val n = context.contentResolver.openInputStream(uri)?.use { it.readNBytes(head, 0, 4) } ?: throw IOException("file non leggibile")
        return when {
            n == 4 && head[0] == 'P'.code.toByte() && head[1] == 'K'.code.toByte() -> importSamsungNote(context, uri, folderId)
            n == 4 && String(head, Charsets.US_ASCII) == "%PDF" -> Imported(importPdf(context, uri, folderId, onProgress), samsung = false)
            displayName(context, uri)?.endsWith(".pdf", ignoreCase = true) == true -> Imported(importPdf(context, uri, folderId, onProgress), samsung = false)
            else -> throw IOException("non è un PDF né un file di Samsung Notes")
        }
    }

    /**
     * Nuovo quaderno da un file di Samsung Notes: tratti vettoriali (come scritti, con la pressione),
     * forme, evidenziatori, immagini e PDF di sfondo; titolo e date restano quelli della nota.
     */
    fun importSamsungNote(context: Context, uri: android.net.Uri, folderId: String?): Imported {
        val id = UUID.randomUUID().toString()
        val dir = dirOf(id).apply { mkdirs() }
        val media = File(context.cacheDir, "sdocx-$id").apply { mkdirs() }
        try {
            val note = context.contentResolver.openInputStream(uri)?.use { SamsungNotes.read(it, media) }
                ?: throw IOException("file non leggibile")
            // condivisa due volte: si tiene il quaderno di prima (se esiste ancora)
            val key = if (note.created > 0) "${note.created}|${note.modified}|${note.title.orEmpty()}" else null
            val before = key?.let { k -> synchronized(samsungLock) { readSamsungIndex().optString(k) } }
                ?.takeIf { it.isNotEmpty() && File(dirOf(it), META).exists() }
            if (before != null) {
                dir.deleteRecursively()
                return Imported(readMeta(dirOf(before)), samsung = true, duplicate = true)
            }
            val conv = SamsungImport.convert(context, note, File(dir, SOURCE_PDF), media) { f ->
                importImage(context, id, android.net.Uri.fromFile(f))?.first
            }
            val now = System.currentTimeMillis()
            val fileName = displayName(context, uri)
                ?.replace(Regex("\\.sdocx$", RegexOption.IGNORE_CASE), "")
                ?.replace(Regex("_\\d{6}_\\d{6}(_\\d+)?$"), "")   // data e ora che Samsung aggiunge al nome
                ?.replace('_', ' ')
            val meta = NotebookMeta(
                id = id,
                title = (note.title ?: fileName)?.take(120)?.ifBlank { null } ?: "Da Samsung Notes",
                format = conv.format,
                style = conv.style,
                createdAt = note.created.takeIf { it in 1..now } ?: now,
                updatedAt = note.modified.takeIf { it in 1..now } ?: now,
                pageCount = conv.pages.size,
                folderId = folderId,
                fromPdf = conv.fromPdf,
            )
            synchronized(lockFor(id)) {
                atomicWrite(File(dir, STROKES)) { StrokesFile.writeRaw(it, conv.pages) }
                writeMeta(dir, meta)
                // copertina: basta la prima pagina
                val first = StrokesFile.build(StrokesFile.Raw(conv.pages.take(1), complete = true), 2).pages
                writeThumbnail(dir, NotebookDocument(meta, first))
            }
            if (key != null) synchronized(samsungLock) {
                val index = readSamsungIndex().put(key, id)
                atomicWrite(samsungIndexFile) { it.write(index.toString().toByteArray()) }
            }
            return Imported(meta, samsung = true, typedText = note.typedText, skipped = note.skipped + conv.skipped)
        } catch (e: Exception) {
            dir.deleteRecursively()
            throw if (e is IOException) e else IOException(e.message ?: e.javaClass.simpleName, e)
        } finally {
            media.deleteRecursively()
        }
    }

    // ---------------- piani di riordino (vedi PlanFile) ----------------

    /** Il piano di riordino contenuto nel file, o null se il file non è un piano. */
    internal fun readPlan(context: Context, uri: android.net.Uri): PlanFile.Plan? = runCatching {
        context.contentResolver.openInputStream(uri)?.use { input ->
            val bytes = input.readNBytes(PLAN_MAX_BYTES + 1)
            val first = bytes.firstOrNull { !it.toInt().toChar().isWhitespace() }
            if (bytes.size > PLAN_MAX_BYTES || first != '{'.code.toByte()) null else PlanFile.parse(String(bytes, Charsets.UTF_8))
        }
    }.getOrNull()

    /** Quaderni del piano presenti in libreria: chiave della nota → id del quaderno. */
    internal fun resolvePlan(plan: PlanFile.Plan): Map<String, String> {
        val index = synchronized(samsungLock) { readSamsungIndex() }
        val all = list()
        val ids = all.mapTo(HashSet()) { it.id }
        return plan.notebooks.mapNotNull { nb ->
            val id = index.optString(nb.note).takeIf { it in ids } ?: all.firstOrNull { it.title == nb.title }?.id
            id?.let { nb.note to it }
        }.toMap()
    }

    /** Esito di un piano: quaderni messi al loro posto, collegamenti aggiunti, note non trovate (titoli). */
    class PlanResult(val placed: Int, val links: Int, val missing: List<String>)

    /**
     * Applica il piano: crea le cartelle che mancano (le altre si riusano, per nome), sposta i quaderni,
     * aggiunge i collegamenti. Si può ripetere: i collegamenti già presenti non si duplicano.
     */
    internal fun applyPlan(plan: PlanFile.Plan): PlanResult {
        val ids = resolvePlan(plan)
        val folderIds = HashMap<List<String>, String>()
        fun folderFor(path: List<String>): String? {
            if (path.isEmpty()) return null
            folderIds[path]?.let { return it }
            val parent = folderFor(path.dropLast(1))
            val f = folders().firstOrNull { it.parentId == parent && it.name == path.last() }
                ?: createFolder(path.last(), parent, plan.folders.firstOrNull { it.path == path }?.color)
            folderIds[path] = f.id
            return f.id
        }
        plan.folders.forEach { folderFor(it.path) }
        var placed = 0
        val left = HashSet<String>()   // cartelle da cui i quaderni sono usciti
        for (nb in plan.notebooks) {
            val id = ids[nb.note] ?: continue
            readMeta(dirOf(id)).folderId?.let(left::add)
            moveNotebook(id, folderFor(nb.folder))
            placed++
        }
        // cartelle rimaste vuote (come «Samsung Notes» dopo l'import): via, non servono più
        val kept = folderIds.values.toSet()
        val notebooksNow = list()
        for (fid in left - kept) {
            if (notebooksNow.none { it.folderId == fid } && folders().none { it.parentId == fid }) deleteFolder(fid)
        }
        // collegamenti: per ogni quaderno di partenza si riscrive strokes.bin una volta sola
        var added = 0
        val pageIds = HashMap<String, List<String>>()
        fun pagesOf(id: String) = pageIds.getOrPut(id) { readRaw(id).raw.pages.map { it.id } }
        for ((from, links) in plan.links.groupBy { it.from }) {
            val id = ids[from] ?: continue
            synchronized(lockFor(id)) {
                val dir = dirOf(id)
                val raw = readRaw(id)
                if (raw.fromBackup || !raw.raw.complete) return@synchronized   // quaderno da recuperare: non si tocca
                val pages = raw.raw.pages.toMutableList()
                var changed = false
                for (l in links) {
                    val to = ids[l.to] ?: continue
                    val page = pages.getOrNull(l.page) ?: continue
                    val targetPages = if (to == id) pages.map { it.id } else pagesOf(to)
                    // pagina che non c'è: si collega il quaderno intero
                    val pageId = targetPages.getOrNull(l.toPage) ?: ""
                    val link = PageLink(l.x, l.y, l.w, l.h, if (to == id) null else to, pageId, l.toPage.coerceAtLeast(0), l.pointX, l.pointY)
                    if (page.links.any { it.notebookId == link.notebookId && it.pageId == pageId && it.x == l.x && it.y == l.y }) continue
                    pages[l.page] = StrokesFile.RawPage(page.strokes, page.images, page.pdfPage, page.bookmark, page.id, page.links + link)
                    changed = true
                    added++
                }
                if (changed) {
                    atomicWrite(File(dir, STROKES), backup = File(dir, STROKES_BACKUP)) { StrokesFile.writeRaw(it, pages) }
                    val meta = readMeta(dir)
                    writeMeta(dir, meta.copy(linkTargets = pages.flatMap { it.links }.mapNotNull { it.notebookId }.distinct()))
                    pageIds.remove(id)
                }
            }
        }
        return PlanResult(placed, added, plan.notebooks.filter { it.note !in ids }.map { it.title.ifBlank { it.note } })
    }

    fun displayName(context: Context, uri: android.net.Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/')

    /** Quaderno letto dal disco ma non ancora ricostruito (vedi [build]). */
    internal class RawNotebook(val meta: NotebookMeta, val raw: StrokesFile.Raw, val fromBackup: Boolean)

    /** Quaderno pronto; [notice] spiega un eventuale recupero (copia di sicurezza, tratti saltati). */
    class Loaded(val doc: NotebookDocument, val notice: String?)

    /**
     * Prima metà dell'apertura, veloce: legge meta.json e strokes.bin. Se strokes.bin manca o è
     * rotto si usa la copia di sicurezza (il salvataggio precedente); il file rotto resta da parte.
     */
    internal fun readRaw(id: String): RawNotebook = synchronized(lockFor(id)) {
        val dir = dirOf(id)
        val meta = readMeta(dir)
        val main = File(dir, STROKES)
        val backup = File(dir, STROKES_BACKUP)
        val a = if (main.exists()) StrokesFile.parse(main.readBytes()) else null
        if (a != null && a.complete) return RawNotebook(meta, a, fromBackup = false)
        if (a != null) {
            val keep = File(dir, STROKES_BROKEN)
            if (!keep.exists()) runCatching { main.copyTo(keep) }
        }
        val b = if (backup.exists()) StrokesFile.parse(backup.readBytes()) else null
        when {
            b != null && (b.complete || b.strokeCount > (a?.strokeCount ?: -1)) -> RawNotebook(meta, b, fromBackup = true)
            a != null -> RawNotebook(meta, a, fromBackup = false)
            else -> RawNotebook(meta, StrokesFile.Raw(emptyList(), complete = true), fromBackup = false)
        }
    }

    /** Seconda metà, lenta: ricostruisce la geometria dei tratti su tutti i core. Fuori dal lock. */
    internal fun build(raw: RawNotebook, cancelled: () -> Boolean = { false }, onProgress: (Float) -> Unit = {}): Loaded {
        val threads = Runtime.getRuntime().availableProcessors()
        val built = StrokesFile.build(raw.raw, threads, cancelled, onProgress)
        val doc = NotebookDocument(raw.meta, built.pages.ifEmpty { mutableListOf(PageModel()) })
        val notes = buildList {
            if (raw.fromBackup) add("Ripristinata la copia di sicurezza dell'ultimo salvataggio")
            else if (!raw.raw.complete) add("File in parte danneggiato: recuperato tutto il leggibile")
            if (built.skipped > 0) add("${built.skipped} tratti illeggibili saltati")
        }
        return Loaded(doc, notes.joinToString(" · ").ifEmpty { null })
    }

    /**
     * Salva tratti e meta.json; con [cover] anche la copertina, ma solo se la prima pagina è cambiata
     * dall'ultima volta (scrivendo sulle altre pagine non serve rifarla).
     */
    fun save(doc: NotebookDocument, cover: Boolean = true) {
        val id = doc.meta.id
        synchronized(lockFor(id)) {
            val dir = dirOf(id)
            if (!dir.exists()) return   // eliminato nel frattempo
            val t0 = android.os.SystemClock.uptimeMillis()
            atomicWrite(File(dir, STROKES), backup = File(dir, STROKES_BACKUP)) { StrokesFile.write(it, doc.pages) }
            val t1 = android.os.SystemClock.uptimeMillis()
            // titolo, cartella, preferito e tag li cambia la libreria, anche da un'altra finestra
            // mentre il quaderno è aperto qui: quelli valgono come sono su disco
            val disk = runCatching { readMeta(dir) }.getOrNull()
            val meta = doc.meta.copy(
                title = disk?.title ?: doc.meta.title,
                folderId = if (disk != null) disk.folderId else doc.meta.folderId,
                favorite = disk?.favorite ?: doc.meta.favorite,
                tags = disk?.tags ?: doc.meta.tags,
                updatedAt = System.currentTimeMillis(),
                pageCount = doc.pages.size,
                linkTargets = doc.pages.flatMap { it.links }.mapNotNull { it.notebookId }.distinct(),
            )
            writeMeta(dir, meta)
            doc.meta = meta
            if (cover) writeCoverIfChanged(dir, doc)
            android.util.Log.i("Tratto", "salvato: tratti ${t1 - t0} ms, copertina ${android.os.SystemClock.uptimeMillis() - t1} ms")
        }
    }

    /** Solo la copertina, se è rimasta indietro rispetto alla prima pagina (vedi [save]). */
    fun saveCover(doc: NotebookDocument) = synchronized(lockFor(doc.meta.id)) {
        val dir = dirOf(doc.meta.id)
        if (dir.exists()) writeCoverIfChanged(dir, doc)
    }

    private fun writeCoverIfChanged(dir: File, doc: NotebookDocument) {
        val sig = coverSignature(doc)
        if (coverSigs[doc.meta.id] == sig && File(dir, THUMB).exists()) return
        writeThumbnail(dir, doc)
        coverSigs[doc.meta.id] = sig
    }

    /** Impronta della prima pagina: i tratti e le foto sono immutabili, basta chi sono (e la carta). */
    private fun coverSignature(doc: NotebookDocument): Long {
        val p = doc.pages.firstOrNull() ?: return 0L
        var h = 1125899906842597L
        fun mix(x: Int) { h = 31 * h + x }
        mix(doc.meta.format.hashCode())
        mix(doc.meta.style.hashCode())
        mix(p.pdfPage)
        mix(p.strokes.size)
        for (ns in p.strokes) mix(System.identityHashCode(ns))
        mix(p.images.size)
        for (img in p.images) mix(System.identityHashCode(img))
        return h
    }

    /** File di un'immagine del quaderno. */
    fun imageFile(id: String, name: String): File = File(File(dirOf(id), IMAGES), name)

    /**
     * Copia un'immagine scelta dall'utente dentro il quaderno, ridotta a [maxSide] px sul lato lungo.
     * Ritorna (nome file, larghezza px, altezza px) o null se non leggibile.
     */
    fun importImage(context: Context, id: String, uri: android.net.Uri, maxSide: Int = 2048): Triple<String, Int, Int>? = runCatching {
        val source = android.graphics.ImageDecoder.createSource(context.contentResolver, uri)
        val bmp = android.graphics.ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            val s = maxOf(info.size.width, info.size.height)
            if (s > maxSide) {
                val k = maxSide.toFloat() / s
                decoder.setTargetSize((info.size.width * k).toInt().coerceAtLeast(1), (info.size.height * k).toInt().coerceAtLeast(1))
            }
            decoder.allocator = android.graphics.ImageDecoder.ALLOCATOR_SOFTWARE
        }
        // PNG solo se c'è trasparenza vera; il resto (foto, screenshot) in WebP, che pesa molto meno
        val transparent = !ImageLoader.isOpaque(bmp)
        val name = UUID.randomUUID().toString() + if (transparent) ".png" else ".webp"
        val file = imageFile(id, name).apply { parentFile?.mkdirs() }
        atomicWrite(file) {
            if (transparent) {
                bmp.compress(Bitmap.CompressFormat.PNG, 100, it)
            } else {
                bmp.setHasAlpha(false)   // niente piano alfa nel file
                bmp.compress(Bitmap.CompressFormat.WEBP_LOSSY, WEBP_QUALITY, it)
            }
        }
        Triple(name, bmp.width, bmp.height).also { bmp.recycle() }
    }.getOrNull()

    /** Copia un'immagine da un quaderno a un altro (incolla fra quaderni); ritorna il nuovo nome. */
    fun copyImage(fromId: String, toId: String, name: String): String? = runCatching {
        val src = imageFile(fromId, name)
        val newName = UUID.randomUUID().toString() + "." + src.extension
        val dst = imageFile(toId, newName).apply { parentFile?.mkdirs() }
        src.copyTo(dst)
        newName
    }.getOrNull()

    // foto rimpicciolite per le copertine: la copertina si rifà a ogni salvataggio, la foto no
    private val thumbImages = object : android.util.LruCache<String, Bitmap>(12 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
    }

    private fun thumbImage(id: String, name: String): Bitmap? =
        thumbImages.get(name) ?: ImageLoader.decode(imageFile(id, name), 400)?.also { thumbImages.put(name, it) }

    /** Copertina (prima pagina) per la libreria; può non esistere per quaderni vecchi. */
    fun thumbnail(id: String): File = File(dirOf(id), THUMB)

    // pagine del PDF rimpicciolite per le copertine, come le foto
    private val thumbPdf = android.util.LruCache<String, PdfPages.Rendered>(6)

    private fun thumbPdfPage(id: String, page: Int): PdfPages.Rendered? {
        val key = "$id:$page"
        return thumbPdf.get(key) ?: PdfPages.renderOnce(pdfFile(id), page, THUMB_WIDTH)?.also { thumbPdf.put(key, it) }
    }

    private fun writeThumbnail(dir: File, doc: NotebookDocument) {
        runCatching {
            val bmp = PageRenderer.thumbnail(
                doc, 0, THUMB_WIDTH,
                images = { img -> thumbImage(doc.meta.id, img.file) },
                pdf = { page -> thumbPdfPage(doc.meta.id, page) },
            )
            try {
                atomicWrite(File(dir, THUMB)) { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            } finally {
                bmp.recycle()
            }
        }
    }

    fun rename(id: String, title: String) = synchronized(lockFor(id)) {
        val dir = dirOf(id)
        val meta = readMeta(dir)
        writeMeta(dir, meta.copy(title = title.ifBlank { meta.title }, updatedAt = System.currentTimeMillis()))
    }

    /** Aggiunge o toglie dai preferiti; la data di modifica non cambia (l'ordine resta quello). */
    fun setFavorite(id: String, favorite: Boolean) = synchronized(lockFor(id)) {
        val dir = dirOf(id)
        if (dir.exists()) writeMeta(dir, readMeta(dir).copy(favorite = favorite))
    }

    /** Sposta un quaderno in un'altra cartella (null = radice). */
    fun moveNotebook(id: String, folderId: String?) = synchronized(lockFor(id)) {
        val dir = dirOf(id)
        writeMeta(dir, readMeta(dir).copy(folderId = folderId))
    }

    // ---------------- cartelle (filesDir/folders.json) ----------------

    private val foldersFile = File(root.parentFile, "folders.json")

    fun folders(): List<Folder> = synchronized(foldersLock) { readFolders() }

    fun createFolder(name: String, parentId: String?, color: Int? = null): Folder = synchronized(foldersLock) {
        val f = Folder(UUID.randomUUID().toString(), name.ifBlank { "Nuova cartella" }, parentId, System.currentTimeMillis(), color)
        writeFolders(readFolders() + f)
        f
    }

    fun renameFolder(id: String, name: String) = synchronized(foldersLock) {
        writeFolders(readFolders().map { if (it.id == id && name.isNotBlank()) it.copy(name = name) else it })
    }

    /** Sposta una cartella dentro un'altra (null = radice); mai dentro sé stessa o una sua sottocartella. */
    fun moveFolder(id: String, parentId: String?) = synchronized(foldersLock) {
        val all = readFolders()
        var p = parentId
        while (p != null) {
            if (p == id) return@synchronized
            p = all.firstOrNull { it.id == p }?.parentId
        }
        writeFolders(all.map { if (it.id == id) it.copy(parentId = parentId) else it })
    }

    /** Colore della cartella (null = quello di serie). */
    fun setFolderColor(id: String, color: Int?) = synchronized(foldersLock) {
        writeFolders(readFolders().map { if (it.id == id) it.copy(color = color) else it })
    }

    /** Elimina la cartella: sottocartelle e quaderni risalgono alla cartella superiore. */
    fun deleteFolder(id: String) {
        val parent = synchronized(foldersLock) {
            val all = readFolders()
            val target = all.firstOrNull { it.id == id } ?: return
            writeFolders(all.filter { it.id != id }.map { if (it.parentId == id) it.copy(parentId = target.parentId) else it })
            target.parentId
        }
        list().filter { it.folderId == id }.forEach { moveNotebook(it.id, parent) }
    }

    private fun readFolders(): List<Folder> = runCatching {
        if (!foldersFile.exists()) return emptyList()
        val arr = org.json.JSONArray(foldersFile.readText())
        (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            Folder(
                o.getString("id"),
                o.getString("name"),
                o.optString("parentId").ifBlank { null },
                o.optLong("createdAt"),
                if (o.has("color")) o.getInt("color") else null,
            )
        }
    }.getOrDefault(emptyList())

    private fun writeFolders(list: List<Folder>) {
        val arr = org.json.JSONArray()
        list.forEach {
            val o = JSONObject().put("id", it.id).put("name", it.name).put("parentId", it.parentId ?: "").put("createdAt", it.createdAt)
            it.color?.let { c -> o.put("color", c) }
            arr.put(o)
        }
        atomicWrite(foldersFile) { it.write(arr.toString(2).toByteArray()) }
        changes.incrementAndGet()
    }

    fun delete(id: String) {
        synchronized(lockFor(id)) { dirOf(id).deleteRecursively() }
        lastPositions.remove(id)
        changes.incrementAndGet()
    }

    // ---------------- tag (filesDir/tags.json) ----------------

    private val tagsFile = File(root.parentFile, "tags.json")

    fun tags(): List<Tag> = synchronized(tagsLock) { readTags() }

    fun createTag(name: String, color: Int): Tag = synchronized(tagsLock) {
        val t = Tag(UUID.randomUUID().toString(), name.trim().ifBlank { "Tag" }, color)
        writeTags(readTags() + t)
        t
    }

    fun updateTag(id: String, name: String, color: Int) = synchronized(tagsLock) {
        writeTags(readTags().map { if (it.id == id) it.copy(name = name.trim().ifBlank { it.name }, color = color) else it })
    }

    /** Elimina il tag e lo toglie da tutti i quaderni (i quaderni restano). */
    fun deleteTag(id: String) {
        synchronized(tagsLock) { writeTags(readTags().filter { it.id != id }) }
        list().filter { id in it.tags }.forEach { setTag(it.id, id, false) }
    }

    /** Mette o toglie un tag a un quaderno; la data di modifica non cambia. */
    fun setTag(notebookId: String, tagId: String, on: Boolean) = synchronized(lockFor(notebookId)) {
        val dir = dirOf(notebookId)
        if (!dir.exists()) return@synchronized
        val m = readMeta(dir)
        val tags = if (on) (m.tags + tagId).distinct() else m.tags - tagId
        if (tags != m.tags) writeMeta(dir, m.copy(tags = tags))
    }

    private fun readTags(): List<Tag> = runCatching {
        if (!tagsFile.exists()) return emptyList()
        val arr = org.json.JSONArray(tagsFile.readText())
        (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            Tag(o.getString("id"), o.getString("name"), o.getInt("color"))
        }
    }.getOrDefault(emptyList())

    private fun writeTags(list: List<Tag>) {
        val arr = org.json.JSONArray()
        list.forEach { arr.put(JSONObject().put("id", it.id).put("name", it.name).put("color", it.color)) }
        atomicWrite(tagsFile) { it.write(arr.toString(2).toByteArray()) }
        changes.incrementAndGet()
    }

    // ---------------- meta.json ----------------

    private fun readMeta(dir: File): NotebookMeta {
        val o = JSONObject(File(dir, META).readText())
        return NotebookMeta(
            id = o.getString("id"),
            title = o.getString("title"),
            format = PageFormat.byName(o.optString("format"), o.optInt("formatW"), o.optInt("formatH")),
            style = PageStyle(
                background = enumOr(o.optString("background"), PageBackground.LINES),
                paper = enumOr(o.optString("paper"), PaperColor.WHITE),
                spacing = enumOr(o.optString("spacing"), LineSpacing.MEDIUM),
                marginLine = o.optBoolean("marginLine", false),
                customPaper = o.optInt("customPaper", 0xFFFFFFFF.toInt()),
            ),
            createdAt = o.optLong("createdAt"),
            updatedAt = o.optLong("updatedAt"),
            pageCount = o.optInt("pageCount", 1),
            folderId = o.optString("folderId").ifBlank { null },
            fromPdf = o.optBoolean("fromPdf", false),
            favorite = o.optBoolean("favorite", false),
            tags = o.optJSONArray("tags")?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty(),
            linkTargets = o.optJSONArray("linkTargets")?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty(),
        )
    }

    private fun writeMeta(dir: File, m: NotebookMeta) {
        val json = JSONObject()
            .put("version", 1)
            .put("id", m.id)
            .put("title", m.title)
            .put("format", m.format.name)
            .put("formatW", m.format.widthPt)
            .put("formatH", m.format.heightPt)
            .put("fromPdf", m.fromPdf)
            .put("background", m.style.background.name)
            .put("paper", m.style.paper.name)
            .put("spacing", m.style.spacing.name)
            .put("marginLine", m.style.marginLine)
            .put("customPaper", m.style.customPaper)
            .put("createdAt", m.createdAt)
            .put("updatedAt", m.updatedAt)
            .put("pageCount", m.pageCount)
            .put("folderId", m.folderId ?: "")
            .put("favorite", m.favorite)
            .put("tags", org.json.JSONArray(m.tags))
            .put("linkTargets", org.json.JSONArray(m.linkTargets))
        atomicWrite(File(dir, META)) { it.write(json.toString(2).toByteArray()) }
        changes.incrementAndGet()
    }

    /**
     * Scrive su un file temporaneo e lo sostituisce al vecchio solo quando è completo e su disco.
     * Con [backup] la versione precedente diventa la copia di sicurezza (se l'app viene chiusa fra i
     * due passaggi, all'apertura si usa quella).
     */
    private fun atomicWrite(target: File, backup: File? = null, block: (FileOutputStream) -> Unit) {
        val tmp = File(target.parentFile, target.name + ".tmp")
        FileOutputStream(tmp).use { fos ->
            block(fos)
            fos.fd.sync()
        }
        if (backup != null && target.exists()) target.renameTo(backup)
        if (!tmp.renameTo(target)) {
            target.delete()
            if (!tmp.renameTo(target)) throw IOException("rename fallito: $target")
        }
    }

    private inline fun <reified E : Enum<E>> enumOr(name: String?, default: E): E =
        enumValues<E>().firstOrNull { it.name == name } ?: default

    companion object {
        /**
         * Cresce a ogni scrittura (quaderni, cartelle, tag). Con più finestre aperte, quella che
         * torna in primo piano rilegge la libreria solo se nel frattempo è cambiato qualcosa.
         */
        val changes = java.util.concurrent.atomic.AtomicInteger()

        // lock condivisi da tutte le istanze (una per finestra, più quelle di export e sync):
        // due finestre non devono scrivere insieme lo stesso file
        private val locks = ConcurrentHashMap<String, Any>()
        private val samsungLock = Any()
        private val foldersLock = Any()
        private val tagsLock = Any()
        /** impronta della prima pagina all'ultima copertina scritta, per quaderno */
        private val coverSigs = ConcurrentHashMap<String, Long>()

        private const val META = "meta.json"
        private const val PLAN_MAX_BYTES = 4 shl 20
        private const val STROKES = "strokes.bin"
        private const val STROKES_BACKUP = "strokes.bak"
        private const val STROKES_BROKEN = "strokes.rotto"
        private const val THUMB = "thumb.png"
        private const val SOURCE_PDF = "source.pdf"
        private const val IMAGES = "images"
        private const val THUMB_WIDTH = 420
        /** WebP delle foto: ~80 è indistinguibile a schermo e pesa circa un terzo di un JPEG al 92. */
        private const val WEBP_QUALITY = 80
    }
}
