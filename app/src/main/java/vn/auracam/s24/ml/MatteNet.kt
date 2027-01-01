package vn.auracam.s24.ml

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.app.ActivityManager
import android.content.Context
import android.util.Log
import vn.auracam.s24.scene.Pixels
import vn.auracam.s24.vision.Cutout
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel

/**
 * IS-Net: tách chủ thể ở 1024×1024 điểm, mịn gấp 16 lần mô hình xem trước. Chỉ dùng cho ảnh chụp.
 * Máy thiếu bộ nhớ hay không chạy được thì trả về null, ảnh vẫn ghép bằng mô hình nhẹ.
 */
class MatteNet(private val context: Context) {
    private var session: OrtSession? = null; private var broken = false
    private val env by lazy { OrtEnvironment.getEnvironment() }

    /** [p] phải là [SIDE]×[SIDE], chụp từ vùng [box] của ảnh. */
    @Synchronized fun cut(p: Pixels, box: FloatArray): Cutout? {
        if (broken) return null
        val m = ActivityManager.MemoryInfo().also { context.getSystemService(ActivityManager::class.java).getMemoryInfo(it) }
        if (m.lowMemory || m.availMem < NEED) { Log.w(TAG, "Còn ${m.availMem shr 20} MB, dùng mô hình nhẹ"); return null }
        return try {
            val t0 = System.nanoTime(); val s = session ?: open().also { session = it }; val n = SIDE * SIDE
            val input = ByteBuffer.allocateDirect(n * 12).order(ByteOrder.nativeOrder()).asFloatBuffer(); val d = p.data
            for (c in 0..2) for (i in 0 until n) input.put(c * n + i, (d.get(i * 4 + c).toInt() and 255) / 255f - 0.5f)
            val a = FloatArray(n)
            OnnxTensor.createTensor(env, input, longArrayOf(1, 3, SIDE.toLong(), SIDE.toLong())).use { x -> s.run(mapOf(s.inputNames.first() to x)).use { r -> (r.get(0) as OnnxTensor).floatBuffer.get(a) } }
            for (i in a.indices) a[i] = a[i].coerceIn(0f, 1f)
            Log.i(TAG, "IS-Net xong trong ${(System.nanoTime() - t0) / 1_000_000} ms"); Cutout(SIDE, SIDE, a, box)
        } catch (e: Throwable) { Log.w(TAG, "IS-Net không chạy được, dùng mô hình nhẹ", e); broken = true; close(); null }
    }

    private fun open(): OrtSession {
        val model = context.assets.openFd("models/isnet.onnx").use { f -> f.createInputStream().channel.use { it.map(FileChannel.MapMode.READ_ONLY, f.startOffset, f.declaredLength) } }
        return OrtSession.SessionOptions().use { o -> o.setIntraOpNumThreads(4); o.setCPUArenaAllocator(false); env.createSession(model, o) }
    }

    /** Trả lại khoảng 200 MB khi app xuống nền. */
    @Synchronized fun close() { runCatching { session?.close() }; session = null }

    companion object { const val SIDE = 1024; private const val TAG = "MatteNet"; private const val NEED = 1300L shl 20 }
}
