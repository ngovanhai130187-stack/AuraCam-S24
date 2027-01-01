package vn.auracam.s24.ui

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import android.os.PowerManager
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import vn.auracam.s24.camera.CameraEngine
import vn.auracam.s24.ml.SegmentationProcessor
import vn.auracam.s24.pipeline.Look
import vn.auracam.s24.render.Heat
import vn.auracam.s24.render.Output
import vn.auracam.s24.render.PhotoJob
import vn.auracam.s24.render.PhotoProcessor
import vn.auracam.s24.render.PhotoResult
import vn.auracam.s24.render.PreviewRenderer
import vn.auracam.s24.render.PreviewStatus
import vn.auracam.s24.scene.Fx
import vn.auracam.s24.scene.ScenePack
import vn.auracam.s24.storage.PackRepository
import vn.auracam.s24.storage.PhotoStore
import vn.auracam.s24.update.Updater
import vn.auracam.s24.vision.Keep
import vn.auracam.s24.vision.Stroke
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

class CameraViewModel(app: Application) : AndroidViewModel(app) {
    private val prefs = app.getSharedPreferences("look", 0)
    private val store = PhotoStore(app); val packs = PackRepository(app)
    private val vision = SegmentationProcessor(app)
    private val photos = PhotoProcessor(app, packs, store, vision)
    private var tripped = false
    val renderer = PreviewRenderer(app, vision, { status = it }, { if (!tripped) { tripped = true; viewModelScope.launch { say("Lỗi xử lý hình: ${it.message ?: it.javaClass.simpleName}") } } })
    val camera = CameraEngine(app, store, renderer::provide)
    val updater = Updater.of(app)

    var scenes by mutableStateOf(packs.all()); private set
    var look by mutableStateOf(load()); private set
    var split by mutableFloatStateOf(0f); private set
    var status by mutableStateOf(PreviewStatus(0, false)); private set
    var heat by mutableStateOf(Heat.COOL); private set
    /** Số ảnh đang xử lý. */
    var working by mutableStateOf(0); private set
    var shooting by mutableStateOf(false); private set
    var last by mutableStateOf<PhotoResult?>(null); private set
    var message by mutableStateOf<String?>(null)
    var options by mutableStateOf(Options.fromJson(prefs.getString("options", null))); private set
    var recipes by mutableStateOf(loadRecipes()); private set
    /** Số giây còn lại của hẹn giờ, 0 là không đếm. */
    var countdown by mutableStateOf(0); private set
    private var timer: Job? = null
    /** Tăng mỗi khi có ảnh mới cần mở ra xem ngay. */
    var openReview by mutableStateOf(0); private set

    val scene: ScenePack? get() = scenes.find { it.id == look.sceneId }

    private val power = app.getSystemService(PowerManager::class.java)
    private val thermal = PowerManager.OnThermalStatusChangedListener { s ->
        heat = when { s >= PowerManager.THERMAL_STATUS_SEVERE -> Heat.HOT; s >= PowerManager.THERMAL_STATUS_MODERATE -> Heat.WARM; else -> Heat.COOL }; renderer.setHeat(heat)
    }

    init {
        File(app.cacheDir, SHOTS).deleteRecursively() // ảnh tạm của lần trước, nếu app bị tắt ngang
        power.addThermalStatusListener(ContextCompat.getMainExecutor(app), thermal)
        renderer.setLook(look); showScene(); updater.check(quiet = true)
    }

    fun say(m: String) { message = m }

    fun start(o: LifecycleOwner) { viewModelScope.launch { try { camera.start(o) } catch (e: Exception) { Log.e(TAG, "Không mở được máy ảnh", e); say("Không mở được máy ảnh. Bạn tắt ứng dụng khác đang dùng máy ảnh rồi mở lại.") } } }

    fun change(l: Look) { val lutChanged = l.lut != look.lut; look = l; renderer.setLook(l); if (lutChanged) showLut(); save(l) }

    /** Chọn cảnh thì lấy luôn hiệu ứng và màu đi kèm; người dùng chỉnh tiếp được. */
    fun pick(p: ScenePack?) {
        change(if (p == null) look.copy(sceneId = Look.NO_SCENE, fx = emptyMap(), lut = "none") else look.copy(sceneId = p.id, fx = p.fx, lut = p.lut, lutAmount = p.lutAmount, blur = p.blur)); showScene()
    }

    private fun showScene() {
        val p = scene
        viewModelScope.launch(Dispatchers.IO) {
            try {
                if (p == null) { renderer.setScene(null, null); return@launch }
                val b = packs.image(p, if (p.video) 512 else 1920); val light = packs.light(p, b)
                if (look.sceneId != p.id) return@launch // đã chọn cảnh khác trong lúc nạp
                if (p.video) renderer.setVideoScene(packs.file(p), light) else renderer.setScene(b, light)
            } catch (e: Exception) { Log.w(TAG, "Không nạp được cảnh", e); withContext(Dispatchers.Main) { say("Không mở được cảnh “${p?.name}”.") } }
        }
        showLut()
    }

    private fun showLut() {
        val p = scene; val name = look.lut
        viewModelScope.launch(Dispatchers.IO) { runCatching { renderer.setLut(packs.lut(p, name)) }.onFailure { withContext(Dispatchers.Main) { say("Không đọc được bảng màu.") } } }
    }

    fun compare(v: Float) { split = v; renderer.setSplit(v) }
    fun set(o: Options) { options = o; prefs.edit().putString("options", o.toJson().toString()).apply() }

    fun saveRecipe(name: String) { recipes = recipes.filter { it.name != name } + Recipe(name, look); storeRecipes(); say("Đã lưu mẫu “$name”.") }
    fun deleteRecipe(r: Recipe) { recipes = recipes - r; storeRecipes() }
    private fun storeRecipes() = prefs.edit().putString("recipes", JSONArray().also { a -> recipes.forEach { a.put(it.look.toJson().put("name", it.name)) } }.toString()).apply()
    private fun loadRecipes(): List<Recipe> = runCatching { JSONArray(prefs.getString("recipes", "[]")).let { a -> List(a.length()) { a.getJSONObject(it).let { o -> Recipe(o.getString("name"), Look.fromJson(o)) } } } }.getOrDefault(emptyList())

    /** Đưa mọi thanh chỉnh về ban đầu, giữ cảnh đang chọn. */
    fun resetLook() { change(look.styledLike(Look())); scene?.let(::pick); say("Đã đặt lại các thanh chỉnh.") }
    fun resetAll() { set(Options()); resetLook() }

    private fun output() = options.let { o ->
        val mark = if (!o.stamp) "" else listOfNotNull(o.stampText.ifBlank { "AuraCam S24" }, if (o.stampDate) SimpleDateFormat("dd/MM/yyyy", Locale.US).format(Date()) else null).joinToString("  ·  ")
        Output(o.longSide, o.jpeg, o.frame, o.keep, mark)
    }

    /** Nút chụp: đếm ngược nếu có hẹn giờ, bấm lần nữa để hủy. */
    fun shoot() {
        if (timer?.isActive == true) { timer?.cancel(); countdown = 0; return }
        if (shooting || !camera.state.value.ready) return
        if (working >= 3) { say("Đang ghép ảnh trước, bạn đợi một chút."); return }
        timer = viewModelScope.launch {
            try { for (s in options.timer downTo 1) { countdown = s; delay(1000) } } finally { countdown = 0 }
            shooting = true
            try { repeat(options.burst) { if (!take()) return@launch } } finally { shooting = false }
        }
    }

    private suspend fun take(): Boolean {
        val name = store.stamp(); val f = temp(name); val p = scene; val ms = withContext(Dispatchers.Default) { if (p?.video == true) renderer.videoPosition() else 0 }
        val job = PhotoJob(f, look, p, ms, options.original, name, output())
        try { withContext(NonCancellable) { camera.shoot(f, name); viewModelScope.launch { finish(job) } } } catch (e: CancellationException) { throw e } catch (e: Exception) { Log.w(TAG, "Chụp lỗi", e); f.delete(); say("Chưa chụp được, bạn thử lại."); return false }
        return true
    }

    /** Ghép một ảnh có sẵn trong máy bằng đúng thiết lập đang chọn. */
    fun useExisting(uri: Uri) {
        viewModelScope.launch {
            val name = store.stamp(); val f = temp(name)
            try { withContext(Dispatchers.IO) { (getApplication<Application>().contentResolver.openInputStream(uri) ?: throw IOException()).use { i -> f.outputStream().use { i.copyTo(it) } } } }
            catch (e: Exception) { f.delete(); say("Không mở được ảnh này."); return@launch }
            finish(PhotoJob(f, look, scene, 0, false, name, output()), open = true)
        }
    }

    /** Ghép lại tấm vừa chụp: đổi cảnh, đổi kiểu hoặc sửa viền. Ảnh cũ trong thư viện được thay bằng ảnh mới. */
    fun redo(strokes: List<Stroke>, look: Look = this.look, pack: ScenePack? = scene) {
        val r = last ?: return; if (working > 0) return
        viewModelScope.launch { finish(r.job.copy(look = look, pack = pack, output = output().copy(keep = options.keep), strokes = strokes), again = true) }
    }

    fun deleteLast() { val r = last ?: return; last = null; store.delete(r.composite); r.job.file.delete(); say(if (r.original != null) "Đã xóa ảnh ghép, ảnh gốc vẫn còn." else "Đã xóa ảnh.") }

    private suspend fun finish(job: PhotoJob, again: Boolean = false, open: Boolean = false) {
        working++; val f = job.file; var kept = false
        try {
            val r = withContext(Dispatchers.IO) { photos.process(job) }; val old = last; last = r; kept = true
            if (old != null && old.job.file != f) old.job.file.delete() // chỉ tấm gần nhất mới sửa lại được
            Log.i(TAG, "Ghép ${r.w}×${r.h} trong ${r.ms} ms")
            if (!r.personFound && job.pack != null) say(if (options.keep == Keep.ANY) "Không tách được vật nào nên giữ nguyên nền." else "Không thấy người trong ảnh nên giữ nguyên nền.")
            if (open || options.openAfter && !again) openReview++
        } catch (e: Throwable) {
            Log.e(TAG, "Ghép lỗi", e)
            if (again) { kept = true; say("Chưa ghép lại được, ảnh cũ vẫn còn."); return }
            // Dù ghép hỏng cũng không để mất ảnh vừa chụp.
            val saved = job.keepOriginal || runCatching { withContext(Dispatchers.IO) { store.saveOriginal(f, job.name + "_goc") } }.isSuccess
            say(if (saved) "Ghép ảnh bị lỗi, ảnh gốc vẫn được lưu." else "Ghép ảnh bị lỗi và không lưu được. Máy còn chỗ trống không?")
        } finally { working--; if (!kept) f.delete() }
    }

    private fun temp(name: String) = File(File(getApplication<Application>().cacheDir, SHOTS).apply { mkdirs() }, "$name.jpg")

    /** App xuống nền thì trả bớt bộ nhớ của mô hình. */
    fun background() { timer?.cancel(); if (working == 0) vision.trim() }

    fun addPack(uri: Uri) {
        viewModelScope.launch {
            try { val p = withContext(Dispatchers.IO) { packs.import(uri) }; scenes = packs.all(); pick(p); say("Đã thêm cảnh “${p.name}”.") }
            catch (e: Exception) { Log.w(TAG, "Không thêm được gói", e); say(e.message?.takeIf { e is IllegalArgumentException || e is IOException } ?: "Không đọc được tệp này.") }
        }
    }

    fun exportPack(p: ScenePack, to: Uri) { viewModelScope.launch { say(runCatching { withContext(Dispatchers.IO) { packs.export(p, to) } }.fold({ "Đã lưu gói “${p.name}”." }, { "Chưa lưu được gói." })) } }
    fun deletePack(p: ScenePack) { if (look.sceneId == p.id) pick(null); packs.delete(p); scenes = packs.all() }
    suspend fun thumbnail(p: ScenePack): Bitmap? = withContext(Dispatchers.IO) { runCatching { packs.image(p, 320) }.getOrNull() }

    /** Ảnh xem trước bảng màu [name] trên cảnh đang chọn. */
    suspend fun swatch(name: String, p: ScenePack?): Bitmap? = withContext(Dispatchers.Default) {
        runCatching {
            val b = Bitmap.createScaledBitmap(packs.image(p ?: scenes.first(), 320), 90, 120, true); val l = packs.lut(p, name); val n = l.n; val px = IntArray(90 * 120); b.getPixels(px, 0, 90, 0, 0, 90, 120)
            for (i in px.indices) {
                val c = px[i]
                fun q(v: Int) = ((v and 255) * (n - 1) / 255f).roundToInt()
                val k = (q(c) * n * n + q(c shr 8) * n + q(c shr 16)) * 3
                fun o(j: Int) = (l.rgb[k + j] * 255).roundToInt()
                px[i] = (255 shl 24) or (o(0) shl 16) or (o(1) shl 8) or o(2)
            }
            Bitmap.createBitmap(px, 90, 120, Bitmap.Config.ARGB_8888)
        }.getOrNull()
    }

    private fun save(l: Look) = prefs.edit().putString("look2", l.toJson().toString()).apply()

    private fun load(): Look {
        val first = packs.all().first { it.id == "moonlit_lake" }.let { Look(it.id, fx = it.fx, lut = it.lut, lutAmount = it.lutAmount, blur = it.blur) }
        return runCatching { Look.fromJson(JSONObject(prefs.getString("look2", null) ?: return first)).takeIf { l -> l.sceneId == Look.NO_SCENE || scenes.any { it.id == l.sceneId } } }.getOrNull() ?: first
    }

    override fun onCleared() { power.removeThermalStatusListener(thermal); photos.release(); vision.release(); renderer.release() }

    private companion object {
        const val TAG = "CameraViewModel"; const val SHOTS = "shots"
    }
}
