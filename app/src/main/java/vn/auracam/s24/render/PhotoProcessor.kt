package vn.auracam.s24.render

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.net.Uri
import android.opengl.GLES30
import android.opengl.GLUtils
import android.util.Log
import androidx.exifinterface.media.ExifInterface
import vn.auracam.s24.gl.Gl
import vn.auracam.s24.gl.GlException
import vn.auracam.s24.gl.Tex
import vn.auracam.s24.ml.SegmentationProcessor
import vn.auracam.s24.ml.Sight
import vn.auracam.s24.pipeline.AutoTone
import vn.auracam.s24.pipeline.CompositePipeline
import vn.auracam.s24.pipeline.Look
import vn.auracam.s24.pipeline.Quality
import vn.auracam.s24.scene.ScenePack
import vn.auracam.s24.storage.PackRepository
import vn.auracam.s24.storage.PhotoStore
import vn.auracam.s24.vision.Keep
import vn.auracam.s24.vision.Stroke
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** [before] và [after] là bản thu nhỏ để xem lại; [job] để ghép lại tấm này với thiết lập khác. */
class PhotoResult(val composite: Uri, val original: Uri?, val before: Bitmap, val after: Bitmap, val personFound: Boolean, val w: Int, val h: Int, val ms: Long, val job: PhotoJob)

/** Khung cắt khi lưu, tính theo rộng chia cao của ảnh dọc; null là giữ cả khung máy ảnh. */
enum class Frame(val label: String, val ratio: Float?) { FULL("3:4", null), TALL("9:16", 9 / 16f), PORTRAIT("4:5", 4 / 5f), SQUARE("1:1", 1f) }

/** Cách lưu ảnh. */
data class Output(val longSide: Int = 4080, val jpeg: Int = 96, val frame: Frame = Frame.FULL, val keep: Keep = Keep.HELD, val stamp: String = "")

/** Một lần ghép ảnh. [replace] là ảnh đã ghép trước đó cần thay. */
data class PhotoJob(val file: File, val look: Look, val pack: ScenePack?, val videoMs: Long, val keepOriginal: Boolean, val name: String, val output: Output, val strokes: List<Stroke> = emptyList(), val original: Uri? = null, val replace: Uri? = null)

fun Gl.upload(b: Bitmap): Tex = create(GLES30.GL_TEXTURE_2D, b.width, b.height, mip = true).also { GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, b, 0); check("nạp ảnh"); mipmap(it) }

fun shaderSource(context: Context): (String) -> String = { context.assets.open("shaders/$it").bufferedReader().use { r -> r.readText() } }

/**
 * Xử lý ảnh chụp ở độ phân giải cao, trên luồng và EGL context riêng nên khung xem trước vẫn chạy.
 * Mỗi lúc chỉ một tấm, để bộ nhớ không dồn lên.
 */
class PhotoProcessor(private val context: Context, private val packs: PackRepository, private val store: PhotoStore, private val vision: SegmentationProcessor) {
    private val thread = Executors.newSingleThreadExecutor { Thread(it, "ghep-anh") }

    private var seen: Triple<String, Keep, Sight>? = null // kết quả nhận diện của tấm gần nhất, để sửa viền cho nhanh

    /** Chạy chờ, gọi từ luồng nền. */
    fun process(job: PhotoJob): PhotoResult = try {
        thread.submit(Callable {
            val original = job.original ?: if (job.keepOriginal) store.saveOriginal(job.file, job.name + "_goc") else null
            var last: Throwable? = null
            for (long in SIZES.filter { it <= job.output.longSide }) try { return@Callable run(job, long, original) } catch (e: OutOfMemoryError) { last = e; seen = null; Log.w(TAG, "Thiếu bộ nhớ ở cạnh $long, thử khổ nhỏ hơn", e) } catch (e: GlException) { last = e; Log.w(TAG, "GPU lỗi ở cạnh $long, thử khổ nhỏ hơn", e) }
            throw last!!
        }).get()
    } catch (e: java.util.concurrent.ExecutionException) { throw e.cause ?: e }

    private fun run(job: PhotoJob, long: Int, original: Uri?): PhotoResult {
        val file = job.file; val look = job.look; val pack = job.pack; val out = job.output
        val t0 = System.nanoTime(); var source: Bitmap? = PackRepository.decode(ImageDecoder.createSource(file), long); val w = source!!.width; val h = source.height
        val crop = window(w, h, out.frame); val before = thumb(cropped(source, crop)); val iso = runCatching { ExifInterface(file).getAttributeInt(ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY, 200) }.getOrDefault(200)
        val noise = (0.005f + 0.011f * sqrt(iso / 1600f)).coerceAtMost(0.03f); val egl = Egl()
        try {
            val gl = Gl(shaderSource(context)); val pipe = CompositePipeline(gl, Quality.PHOTO)
            val raw = gl.upload(source); source.recycle(); source = null // từ đây ảnh gốc chỉ còn trên GPU
            val lit = gl.fbo(w, h, mip = true); pipe.develop(raw, AutoTone.measure(pipe.readSmall(raw, "tone", 256, 256)), look, noise, lit, STRIPS); raw.release(); val src = lit.tex[0]
            val sight = seen?.takeIf { it.first == job.name && it.second == out.keep }?.third ?: vision.photo(w, h, out.keep) { r, a, b -> pipe.readSmall(src, "$a×$b", a, b, r) }.also { seen = Triple(job.name, out.keep, it) }
            val s = vision.decide(sight, out.keep, job.strokes, pipe.readSmall(src, "stats", 256, 256)); pipe.setSubject(s)
            if (pack != null) { val bg = packs.image(pack, max(w, h), job.videoMs); pipe.setScene(gl.upload(bg), packs.light(pack, bg)); bg.recycle() }
            pipe.setLut(packs.lut(pack, look.lut))
            val to = gl.fbo(w, h)
            pipe.render(src, src, look, (System.currentTimeMillis() % 100_000) / 1000f, 0f, to, 0, 0, w, h, STRIPS, noise)
            gl.check("ghép ảnh"); lit.release(); pipe.release()
            val px = ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.nativeOrder()); gl.read(to, px); to.release(); gl.release(); px.rewind()
            val b = cropped(Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply { copyPixelsFromBuffer(px) }, crop); if (out.stamp.isNotBlank()) stamp(b, out.stamp)
            val uri = store.saveComposite(b, job.name, file, out.jpeg); val after = thumb(b); job.replace?.let(store::delete)
            return PhotoResult(uri, original, before, after, s.stats.found, b.width, b.height, (System.nanoTime() - t0) / 1_000_000, job.copy(original = original, replace = uri)).also { b.recycle() }
        } finally { source?.recycle(); egl.release() }
    }

    /** Vùng giữa ảnh theo tỉ lệ đã chọn; ảnh ngang thì xoay tỉ lệ theo. */
    private fun window(w: Int, h: Int, f: Frame): Rect {
        val r = f.ratio?.let { if (w > h) 1 / it else it } ?: return Rect(0, 0, w, h); val cw = min(w, (h * r).toInt()); val ch = min(h, (w / r).toInt()); val x = (w - cw) / 2; val y = (h - ch) / 2
        return Rect(x, y, x + cw, y + ch)
    }
    private fun cropped(b: Bitmap, r: Rect) = if (r.width() == b.width && r.height() == b.height) b else Bitmap.createBitmap(b, r.left, r.top, r.width(), r.height())

    private fun stamp(b: Bitmap, text: String) {
        val s = min(b.width, b.height) * 0.030f
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xF2FFFFFF.toInt(); textSize = s; typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL); letterSpacing = 0.04f; setShadowLayer(s * 0.35f, 0f, s * 0.06f, 0x99000000.toInt()) }
        Canvas(b).drawText(text, s * 1.3f, b.height - s * 1.4f, p)
    }

    private fun thumb(b: Bitmap): Bitmap { val k = 1600f / max(b.width, b.height); return if (k >= 1f) b.copy(Bitmap.Config.ARGB_8888, false) else Bitmap.createScaledBitmap(b, (b.width * k).toInt(), (b.height * k).toInt(), true) }

    fun release() = thread.shutdown()

    private companion object { val SIZES = listOf(4080, 3072, 2048); const val STRIPS = 16; const val TAG = "PhotoProcessor" }
}
