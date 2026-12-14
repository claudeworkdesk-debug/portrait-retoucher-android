package pl.msphotodesign.retoucher

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import pl.msphotodesign.retoucher.engine.FaceDetector
import pl.msphotodesign.retoucher.engine.FaceGeometry
import pl.msphotodesign.retoucher.engine.GlobalParams
import pl.msphotodesign.retoucher.engine.ImageIO
import pl.msphotodesign.retoucher.engine.PersonParams
import pl.msphotodesign.retoucher.engine.RetouchEngine
import kotlin.math.max
import kotlin.math.roundToInt

class EditorViewModel(app: Application) : AndroidViewModel(app) {

    // --- stan widoczny w UI
    var original by mutableStateOf<Bitmap?>(null)
        private set
    var preview by mutableStateOf<Bitmap?>(null)
        private set
    var loading by mutableStateOf(false)
        private set
    var exporting by mutableStateOf(false)
        private set
    var faceCount by mutableStateOf(0)
        private set
    /** -1 = wszystkie osoby, 0.. = konkretna osoba */
    var selected by mutableStateOf(-1)
        private set
    var persons by mutableStateOf<List<PersonParams>>(emptyList())
        private set
    var global by mutableStateOf(GlobalParams())
        private set
    var compareMode by mutableStateOf(false)

    val messages = MutableSharedFlow<String>(extraBufferCapacity = 8)

    // --- dane robocze
    private var sourceUri: Uri? = null
    private var geometries: List<FaceGeometry> = emptyList()
    private var analyses: List<RetouchEngine.FaceAnalysis?> = emptyList()
    private var loadJob: Job? = null
    private val renderTrigger = MutableSharedFlow<Unit>(replay = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    val hasImage: Boolean get() = original != null

    val shownPerson: PersonParams
        get() = persons.getOrNull(max(selected, 0)) ?: PersonParams()

    init {
        viewModelScope.launch {
            renderTrigger.collectLatest { render() }
        }
    }

    // ------------------------------------------------------------------ wczytywanie

    fun openImage(uri: Uri) {
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            loading = true
            try {
                val result = withContext(Dispatchers.Default) {
                    val ctx = getApplication<Application>()
                    val base = ImageIO.decodeOriented(ctx, uri, 2048)

                    var detectionError: String? = null
                    val geos = try {
                        FaceDetector.detect(base)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        detectionError = e.message ?: "błąd"
                        emptyList()
                    }

                    // Proxy do płynnego podglądu: max 1400 px
                    val longest = max(base.width, base.height)
                    val proxy = if (longest <= PROXY_MAX) base else {
                        val k = PROXY_MAX / longest.toFloat()
                        val p = Bitmap.createScaledBitmap(
                            base,
                            max(1, (base.width * k).roundToInt()),
                            max(1, (base.height * k).roundToInt()),
                            true
                        )
                        base.recycle()
                        p
                    }
                    val job = currentCoroutineContext().job
                    val an = geos.map { RetouchEngine.analyze(proxy, it) { job.ensureActive() } }
                    Loaded(proxy, geos, an, detectionError)
                }
                sourceUri = uri
                geometries = result.geos
                analyses = result.analyses
                original = result.proxy
                preview = result.proxy
                faceCount = result.geos.size
                selected = -1
                persons = List(result.geos.size) { PersonParams() }
                global = GlobalParams()
                compareMode = false
                when {
                    result.error != null -> messages.tryEmit("Wykrywanie twarzy nie powiodło się: ${result.error}")
                    result.geos.isEmpty() -> messages.tryEmit("Nie wykryto twarzy – dostępne są ustawienia światła i koloru")
                    else -> messages.tryEmit("Wykryto osób: ${result.geos.size}")
                }
                requestRender()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                messages.tryEmit("Nie udało się otworzyć zdjęcia: ${e.message ?: e.javaClass.simpleName}")
            } finally {
                loading = false
            }
        }
    }

    private class Loaded(
        val proxy: Bitmap,
        val geos: List<FaceGeometry>,
        val analyses: List<RetouchEngine.FaceAnalysis?>,
        val error: String?
    )

    // ------------------------------------------------------------------ parametry

    fun select(index: Int) {
        selected = index
    }

    fun updatePerson(transform: (PersonParams) -> PersonParams) {
        if (persons.isEmpty()) return
        persons = persons.mapIndexed { i, p -> if (selected < 0 || selected == i) transform(p) else p }
        requestRender()
    }

    fun updateGlobal(transform: (GlobalParams) -> GlobalParams) {
        global = transform(global)
        requestRender()
    }

    fun reset() {
        persons = List(persons.size) { PersonParams() }
        global = GlobalParams()
        requestRender()
    }

    private fun requestRender() {
        renderTrigger.tryEmit(Unit)
    }

    // ------------------------------------------------------------------ podgląd (proxy)

    private suspend fun render() {
        val src = original ?: return
        val persons = persons
        val global = global
        val analyses = analyses
        val out = withContext(Dispatchers.Default) {
            val job = currentCoroutineContext().job
            val check = { job.ensureActive() }
            val bmp = src.copy(Bitmap.Config.ARGB_8888, true)
            for (i in analyses.indices) {
                val a = analyses[i] ?: continue
                val p = persons.getOrNull(i) ?: continue
                RetouchEngine.applyFace(bmp, a, p, check)
            }
            RetouchEngine.applyGlobal(bmp, global, check)
            bmp
        }
        preview = out
    }

    // ------------------------------------------------------------------ eksport (pełna rozdzielczość)

    // --- kolejka wydruku (zdjęcia już obrobione i zapisane jako JPG)
    var printQueue by mutableStateOf<List<Uri>>(emptyList())
        private set
    var duplicateSingle by mutableStateOf(false)

    fun clearPrintQueue() {
        printQueue = emptyList()
    }

    fun removeFromPrintQueue(index: Int) {
        printQueue = printQueue.filterIndexed { i, _ -> i != index }
    }

    fun export() = runFullRes { uri ->
        messages.tryEmit("Zapisano w galerii: Pictures/${ImageIO.ALBUM}")
    }

    /** Eksportuje bieżące zdjęcie (pełna rozdzielczość) i dodaje je do kolejki wydruku. */
    fun addToPrintQueue() = runFullRes { uri ->
        printQueue = printQueue + uri
        messages.tryEmit("Dodano do wydruku (w kolejce: ${printQueue.size}). Kopia JPG zapisana w galerii.")
    }

    private fun runFullRes(onDone: (Uri) -> Unit) {
        val source = sourceUri ?: return
        if (exporting) return
        val persons = persons
        val global = global
        val geos = geometries
        viewModelScope.launch {
            exporting = true
            try {
                val saved = withContext(Dispatchers.Default) {
                    val ctx = getApplication<Application>()
                    val full = ImageIO.decodeOriented(ctx, source, null)
                    val check = {}
                    for (i in geos.indices) {
                        val p = persons.getOrNull(i) ?: continue
                        if (!p.isActive) continue
                        val a = RetouchEngine.analyze(full, geos[i], check) ?: continue
                        RetouchEngine.applyFace(full, a, p, check)
                    }
                    RetouchEngine.applyGlobal(full, global, check)
                    val uri = ImageIO.saveJpeg(ctx, full, 96)
                    full.recycle()
                    uri
                }
                onDone(saved)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                messages.tryEmit("Eksport nie powiódł się: ${e.message ?: e.javaClass.simpleName}")
            } finally {
                exporting = false
            }
        }
    }

    companion object {
        const val PROXY_MAX = 1400
    }
}
