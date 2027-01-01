package vn.auracam.s24.ml

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.framework.image.ByteBufferExtractor
import com.google.mediapipe.framework.image.MPImage
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.core.Delegate
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.facelandmarker.FaceLandmarker
import com.google.mediapipe.tasks.vision.imagesegmenter.ImageSegmenter
import vn.auracam.s24.pipeline.Subject
import vn.auracam.s24.pipeline.SubjectStats
import vn.auracam.s24.scene.Pixels
import vn.auracam.s24.vision.BodyParts
import vn.auracam.s24.vision.Cutout
import vn.auracam.s24.vision.Face
import vn.auracam.s24.vision.FaceMapper
import vn.auracam.s24.vision.Keep
import vn.auracam.s24.vision.Stroke
import vn.auracam.s24.vision.SubjectMask
import java.nio.ByteOrder
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToInt

/** Đọc một vùng (trái, trên, phải, dưới) của ảnh về khổ nhỏ cho mô hình. */
typealias RegionReader = (rect: FloatArray, w: Int, h: Int) -> Pixels

/** Những gì mô hình thấy trong một tấm ảnh, chưa quyết định giữ gì. Giữ lại được để sửa viền mà không phải nhận diện lại. */
class Sight(val parts: BodyParts, val cut: Cutout?, val faces: List<Face>, val aspect: Float)

/**
 * Tìm người, tóc, da, áo và khuôn mặt bằng MediaPipe, chạy ngay trên máy.
 * Hai mô hình nằm trên một luồng riêng; mô hình tách người dùng GPU, máy không chạy được thì lùi về CPU.
 */
class SegmentationProcessor(private val context: Context) {
    private val net = MatteNet(context)
    private val thread = Executors.newSingleThreadExecutor { Thread(it, "nhan-dien") }
    private val busy = AtomicBoolean()
    private var segmenter: ImageSegmenter? = null
    private var gpu = true
    private var landmarker: FaceLandmarker? = null
    private val mapper by lazy { FaceMapper(FaceMapper.parseTriangles(context.assets.open("models/face_mesh.txt").bufferedReader().readText())) }
    private var lastParts: BodyParts? = null; private var lastStats: SubjectStats? = null; private var lastFaces: List<Face> = emptyList(); private var count = 0

    val idle get() = !busy.get()

    /** Khung xem trước: bỏ qua nếu khung trước chưa xong, nên không bao giờ dồn hàng. */
    fun live(body: Pixels, face: Pixels, done: (Subject) -> Unit, failed: (Throwable) -> Unit) {
        if (!busy.compareAndSet(false, true)) return
        thread.execute {
            try {
                val p = segment(body).smoothed(lastParts); lastParts = p; p.alpha = SubjectMask.clean(p)
                // Khuôn mặt đổi chậm hơn hình bóng; đang có mặt thì soi lại cách một khung.
                if (lastFaces.isEmpty() || count++ % 2 == 0) lastFaces = faces(face)
                val s = SubjectStats.measure(body, p).smoothed(lastStats); lastStats = s
                done(Subject(SubjectMask.images(p), mapper.map(lastFaces, face.w / face.h.toFloat()), s, p.bounds()))
            } catch (e: Throwable) { Log.w(TAG, "Nhận diện lỗi", e); failed(e) } finally { busy.set(false) }
        }
    }

    /** Đổi máy ảnh hay ống kính thì quên khung cũ. */
    fun forget() { thread.execute { lastParts = null; lastStats = null; lastFaces = emptyList() } }

    /**
     * Ảnh chụp: soi cả ảnh, soi riêng vùng người và vùng đầu, rồi lấy viền mịn từ [MatteNet].
     * [read] được gọi trên luồng đang gọi hàm này, là luồng GL.
     */
    fun photo(w: Int, h: Int, keep: Keep, read: RegionReader): Sight {
        val aspect = w / h.toFloat(); val full = floatArrayOf(0f, 0f, 1f, 1f)
        val small = read(full, SIDE, SIDE); var p = on { segment(small) }
        val k = 960f / maxOf(w, h); val f = read(full, (w * k).roundToInt(), (h * k).roundToInt()); val found = on { faces(f) }
        val mw = if (w >= h) MASK else (MASK * aspect).roundToInt(); val mh = if (h >= w) MASK else (MASK / aspect).roundToInt()
        val b = p.bounds(0.4f); var focus = full
        fun closer(box: FloatArray) { val px = read(box, SIDE, SIDE); val c = on { segment(px) }; p = SubjectMask.refine(p, c, box, mw, mh) }
        if (b != null) {
            val px = (b[2] - b[0]) * 0.18f + 0.02f; val py = (b[3] - b[1]) * 0.12f + 0.02f
            val body = floatArrayOf(maxOf(0f, b[0] - px), maxOf(0f, b[1] - py), minOf(1f, b[2] + px), minOf(1f, b[3] + py))
            if ((body[2] - body[0]) * (body[3] - body[1]) < 0.55f) { closer(body); if (keep != Keep.ANY) focus = body }
            found.sortedByDescending { FaceMapper.width(it, aspect) }.forEach { closer(SubjectMask.headBox(it, aspect)) }
        }
        if (p.w != mw || p.h != mh) p = SubjectMask.refine(p, p, full, mw, mh) // luôn làm việc ở khổ mặt nạ lớn
        val cut = if (b != null || keep == Keep.ANY) net.cut(read(focus, MatteNet.SIDE, MatteNet.SIDE), focus) else null
        return Sight(p, cut, found, aspect)
    }

    /** Quyết định phần giữ lại, tô thêm nét cọ của người dùng, rồi dựng mặt nạ cho GPU. [small] là ảnh thu nhỏ để đo màu. */
    fun decide(s: Sight, keep: Keep, strokes: List<Stroke>, small: Pixels): Subject {
        val p = s.parts; val a = SubjectMask.fuse(p, s.cut, keep); p.alpha = if (strokes.isEmpty()) a else SubjectMask.paint(a, p.w, p.h, strokes)
        return Subject(SubjectMask.images(p), mapper.map(s.faces, s.aspect), SubjectStats.measure(small, p), p.bounds(), s.cut != null)
    }

    /** Trả bớt bộ nhớ khi app xuống nền. */
    fun trim() = net.close()

    private fun <T> on(f: () -> T): T = try { thread.submit(Callable(f)).get() } catch (e: java.util.concurrent.ExecutionException) { throw e.cause ?: e }

    private fun segment(p: Pixels): BodyParts = try { run(p) } catch (e: RuntimeException) {
        if (!gpu) throw e
        Log.w(TAG, "GPU không chạy được mô hình, chuyển sang CPU", e); gpu = false; runCatching { segmenter?.close() }; segmenter = null; run(p)
    }

    private fun run(p: Pixels): BodyParts {
        val s = segmenter ?: ImageSegmenter.createFromOptions(context, ImageSegmenter.ImageSegmenterOptions.builder()
            .setBaseOptions(BaseOptions.builder().setModelAssetPath("models/selfie_multiclass.tflite").setDelegate(if (gpu) Delegate.GPU else Delegate.CPU).build())
            .setRunningMode(RunningMode.IMAGE).setOutputConfidenceMasks(true).setOutputCategoryMask(false).build()).also { segmenter = it }
        val image = image(p)
        val m = try { s.segment(image).confidenceMasks().get() } finally { image.close() }
        check(m.size == 6) { "Mô hình trả về ${m.size} lớp" }
        // 0 là nền; 1 tóc, 2 da thân, 3 da mặt, 4 quần áo, 5 phụ kiện.
        val planes = (1..5).map { i -> val b = ByteBufferExtractor.extract(m[i]).order(ByteOrder.nativeOrder()).asFloatBuffer(); FloatArray(b.remaining()).also(b::get) }
        val r = BodyParts(m[0].width, m[0].height, planes[0], planes[1], planes[2], planes[3], planes[4]); m.forEach(MPImage::close); return r
    }

    private fun faces(p: Pixels): List<Face> {
        val l = landmarker ?: FaceLandmarker.createFromOptions(context, FaceLandmarker.FaceLandmarkerOptions.builder()
            .setBaseOptions(BaseOptions.builder().setModelAssetPath("models/face_landmarker.task").setDelegate(Delegate.CPU).build())
            .setRunningMode(RunningMode.IMAGE).setNumFaces(3).build()).also { landmarker = it }
        val image = image(p)
        return try { l.detect(image).faceLandmarks().map { f -> Face(FloatArray(f.size * 3) { i -> f[i / 3].let { q -> when (i % 3) { 0 -> q.x(); 1 -> q.y(); else -> q.z() } } }) } } finally { image.close() }
    }

    private fun image(p: Pixels): MPImage { p.data.rewind(); return BitmapImageBuilder(Bitmap.createBitmap(p.w, p.h, Bitmap.Config.ARGB_8888).apply { copyPixelsFromBuffer(p.data); p.data.rewind() }).build() }

    fun release() { thread.execute { segmenter?.close(); landmarker?.close(); segmenter = null; landmarker = null; net.close() }; thread.shutdown() }

    companion object {
        const val SIDE = 256
        private const val MASK = 1024
        private const val TAG = "Segmentation"
    }
}
