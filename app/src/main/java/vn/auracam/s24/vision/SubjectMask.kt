package vn.auracam.s24.vision

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Xác suất từng vùng, 0..1, khổ [w]×[h]. Thứ tự lớp như mô hình selfie_multiclass. */
class BodyParts(val w: Int, val h: Int, val hair: FloatArray, val body: FloatArray, val face: FloatArray, val clothes: FloatArray, val other: FloatArray) {
    /** Đường cắt cuối cùng sau khi dọn và gộp mô hình; null thì lấy tổng các lớp. */
    var alpha: FloatArray? = null
    fun sum(i: Int) = (hair[i] + body[i] + face[i] + clothes[i] + other[i]).coerceIn(0f, 1f)
    fun person(i: Int) = alpha?.get(i) ?: sum(i)
    val planes get() = listOf(hair, body, face, clothes, other)

    /** Làm mượt theo thời gian cho khung xem trước, chỗ đổi mạnh thì theo ngay. */
    fun smoothed(prev: BodyParts?): BodyParts {
        if (prev == null || prev.w != w || prev.h != h) return this
        planes.zip(prev.planes).forEach { (now, old) ->
            for (i in now.indices) { val d = now[i] - old[i]; val k = 0.55f + 0.45f * min(1f, kotlin.math.abs(d) * 2.5f); now[i] = old[i] + d * k }
        }
        return this
    }

    /** Khung bao người (trái, trên, phải, dưới) theo 0..1, null nếu không có ai. */
    fun bounds(level: Float = 0.5f): FloatArray? {
        var x0 = w; var y0 = h; var x1 = -1; var y1 = -1; var n = 0
        for (y in 0 until h) for (x in 0 until w) if (person(y * w + x) > level) { n++; x0 = min(x0, x); x1 = max(x1, x); y0 = min(y0, y); y1 = max(y1, y) }
        if (n < w * h / 400) return null
        return floatArrayOf(x0 / w.toFloat(), y0 / h.toFloat(), (x1 + 1f) / w, (y1 + 1f) / h)
    }
}

/** Alpha của một mô hình tách nền, phủ vùng [box] (trái, trên, phải, dưới) của ảnh. */
class Cutout(val w: Int, val h: Int, val a: FloatArray, val box: FloatArray)

/** Giữ lại những gì khi thay nền. */
enum class Keep(val label: String, val note: String) {
    PERSON("Chỉ người", "Bỏ hết đồ vật xung quanh."),
    HELD("Người và đồ đi kèm", "Giữ cả túi, gấu bông, hoa đang cầm."),
    ANY("Vật bất kỳ", "Dùng cho thú cưng, món ăn, đồ vật."),
}

/** Một nét cọ sửa viền: các điểm x, y theo 0..1, bán kính theo cạnh ngắn của ảnh. */
class Stroke(val points: FloatArray, val radius: Float, val add: Boolean)

/** Mặt nạ sẵn sàng đưa lên GPU. */
class MaskImages(val w: Int, val h: Int, val mask: ByteBuffer, val parts: ByteBuffer)

object SubjectMask {
    /** r: người, g: người đã nhòe (vùng chắc chắn trong/ngoài); parts: tóc, da thân, da mặt, áo. */
    fun images(p: BodyParts): MaskImages {
        val n = p.w * p.h; val a = FloatArray(n) { p.person(it) }; val soft = box(box(a, p.w, p.h, max(1, p.w / 64)), p.w, p.h, max(1, p.w / 64))
        val m = direct(n); val q = direct(n)
        for (i in 0 until n) {
            m.put(b(a[i])).put(b(soft[i])).put(0).put(-1)
            q.put(b(p.hair[i])).put(b(p.body[i])).put(b(p.face[i])).put(b(p.clothes[i]))
        }
        m.flip(); q.flip(); return MaskImages(p.w, p.h, m, q)
    }

    /** Dọn mặt nạ: dứt khoát trong/ngoài, lấp lỗ bên trong người, bỏ mảnh vụn rời. */
    fun clean(p: BodyParts): FloatArray {
        val n = p.w * p.h; val a = FloatArray(n) { smooth(0.28f, 0.72f, p.sum(it)) }
        val on = components(p.w, p.h) { a[it] > 0.5f }; val big = on.size.maxOrNull() ?: 0
        for (i in 0 until n) if (on.id[i] >= 0 && on.size[on.id[i]] < max(n / 400, big / 20)) a[i] = 0f
        // Lỗ không chạm mép ảnh: lấp nếu nhỏ, hoặc mô hình chỉ hơi ngờ vực. Khoảng hở thật giữa tay và thân vẫn còn.
        val off = components(p.w, p.h) { a[it] <= 0.5f }; val s = FloatArray(off.size.size); for (i in 0 until n) if (off.id[i] >= 0) s[off.id[i]] += p.sum(i)
        for (i in 0 until n) { val k = off.id[i]; if (k >= 0 && !off.edge[k] && (off.size[k] < n / 1500 || s[k] / off.size[k] > 0.18f)) a[i] = 1f }
        return a
    }

    /**
     * Gộp hai mô hình. [p] biết đâu là người nhưng viền thô; [c] viền rất mịn nhưng không biết đó là gì.
     * Hai bên khớp nhau thì lấy viền của [c]; không khớp thì tin [p], để không mất người.
     */
    fun fuse(p: BodyParts, c: Cutout?, keep: Keep): FloatArray {
        val a = clean(p); if (c == null) return a
        val w = p.w; val h = p.h; val n = w * h; val s = FloatArray(n)
        for (y in 0 until h) for (x in 0 until w) {
            val u = ((x + 0.5f) / w - c.box[0]) / (c.box[2] - c.box[0]); val v = ((y + 0.5f) / h - c.box[1]) / (c.box[3] - c.box[1])
            if (u in 0f..1f && v in 0f..1f) s[y * w + x] = sample(c.a, c.w, c.h, u, v)
        }
        var person = 0f; var both = 0f; for (i in 0 until n) { person += a[i]; both += min(a[i], s[i]) }
        if (keep == Keep.ANY) return FloatArray(n) { max(s[it], a[it]) }
        if (person < n / 250f) return a
        val agree = both / person; val r = max(2, w / 40)
        val near = box(a, w, h, r); val out = FloatArray(n)
        if (agree > 0.55f) {
            // Chỗ hai mô hình cãi nhau: mảng lớn mà [p] rất chắc thì vẫn là người (ví dụ chân bị [c] bỏ sót).
            val miss = components(w, h) { a[it] > 0.5f && s[it] < 0.5f }; val sure = FloatArray(miss.size.size); for (i in 0 until n) if (miss.id[i] >= 0) sure[miss.id[i]] += p.sum(i)
            for (i in 0 until n) {
                val k = miss.id[i]; val lost = k >= 0 && miss.size[k] > person * 0.02f && sure[k] / miss.size[k] > 0.85f
                out[i] = if (lost) a[i] else if (keep == Keep.PERSON) s[i] * smooth(0.02f, 0.20f, near[i]) else s[i]
            }
        } else for (i in 0 until n) out[i] = if (keep == Keep.PERSON) a[i] else max(a[i], smooth(0.35f, 0.8f, s[i]))
        // Đồ vật [c] giữ lại phải dính với người; thứ đứng riêng ngoài nền thì bỏ.
        val on = components(w, h) { out[it] > 0.35f }; val touch = FloatArray(on.size.size); for (i in 0 until n) if (on.id[i] >= 0) touch[on.id[i]] += a[i]
        val own = FloatArray(n) { if (on.id[it] >= 0 && touch[on.id[it]] < max(8f, on.size[on.id[it]] * 0.04f)) 1f else 0f }
        val drop = box(own, w, h, 2); for (i in 0 until n) out[i] *= 1f - min(1f, drop[i] * 2f)
        return out
    }

    /** Tô các nét cọ của người dùng lên [a]. */
    fun paint(a: FloatArray, w: Int, h: Int, strokes: List<Stroke>): FloatArray {
        val o = a.copyOf(); val side = min(w, h)
        for (s in strokes) {
            val r = max(1.5f, s.radius * side); val to = if (s.add) 1f else 0f; val cover = FloatArray(w * h); val m = s.points.size / 2
            for (k in 0 until max(1, m - 1)) {
                val x0 = s.points[k * 2] * w; val y0 = s.points[k * 2 + 1] * h; val j = min(k + 1, m - 1); val x1 = s.points[j * 2] * w; val y1 = s.points[j * 2 + 1] * h
                val dx = x1 - x0; val dy = y1 - y0; val l = dx * dx + dy * dy
                for (y in max(0, (min(y0, y1) - r).toInt())..min(h - 1, (max(y0, y1) + r).toInt())) for (x in max(0, (min(x0, x1) - r).toInt())..min(w - 1, (max(x0, x1) + r).toInt())) {
                    val px = x + 0.5f; val py = y + 0.5f; val t = if (l > 0f) (((px - x0) * dx + (py - y0) * dy) / l).coerceIn(0f, 1f) else 0f
                    val d = kotlin.math.hypot(px - x0 - dx * t, py - y0 - dy * t) / r; val i = y * w + x; cover[i] = max(cover[i], 1f - smooth(0.75f, 1f, d))
                }
            }
            for (i in o.indices) o[i] += (to - o[i]) * cover[i]
        }
        return o
    }

    private class Parts(val id: IntArray, val size: IntArray, val edge: BooleanArray)

    /** Chia các điểm thỏa [on] thành từng mảng liền nhau. */
    private fun components(w: Int, h: Int, on: (Int) -> Boolean): Parts {
        val id = IntArray(w * h) { -1 }; val stack = IntArray(w * h); val size = ArrayList<Int>(); val edge = ArrayList<Boolean>()
        for (start in id.indices) {
            if (id[start] >= 0 || !on(start)) continue
            val k = size.size; var top = 0; var count = 0; var e = false; stack[top++] = start; id[start] = k
            fun push(j: Int) { if (id[j] < 0 && on(j)) { id[j] = k; stack[top++] = j } }
            while (top > 0) {
                val i = stack[--top]; val x = i % w; val y = i / w; count++
                if (x > 0) push(i - 1) else e = true; if (x < w - 1) push(i + 1) else e = true; if (y > 0) push(i - w) else e = true; if (y < h - 1) push(i + w) else e = true
            }
            size.add(count); edge.add(e)
        }
        return Parts(id, size.toIntArray(), edge.toBooleanArray())
    }

    fun smooth(a: Float, b: Float, x: Float): Float { val t = ((x - a) / (b - a)).coerceIn(0f, 1f); return t * t * (3 - 2 * t) }

    /**
     * Đặt kết quả tách ở vùng cắt [box] (trái, trên, phải, dưới) lên kết quả của cả ảnh, mép hòa dần.
     * Mô hình chỉ nhìn 256×256 điểm, nên cắt riêng vùng đầu cho thấy tóc rõ gấp vài lần.
     */
    fun refine(whole: BodyParts, crop: BodyParts, box: FloatArray, w: Int, h: Int): BodyParts {
        val out = BodyParts(w, h, FloatArray(w * h), FloatArray(w * h), FloatArray(w * h), FloatArray(w * h), FloatArray(w * h))
        val bw = box[2] - box[0]; val bh = box[3] - box[1]
        for (y in 0 until h) for (x in 0 until w) {
            val u = (x + 0.5f) / w; val v = (y + 0.5f) / h; val cu = (u - box[0]) / bw; val cv = (v - box[1]) / bh
            // Mép vùng cắt trùng mép ảnh thì không cần hòa.
            val dl = if (box[0] <= 0f) 1f else cu; val dr = if (box[2] >= 1f) 1f else 1 - cu; val dt = if (box[1] <= 0f) 1f else cv; val db = if (box[3] >= 1f) 1f else 1 - cv
            val k = if (cu < 0 || cu > 1 || cv < 0 || cv > 1) 0f else (min(min(dl, dr), min(dt, db)) / 0.14f).coerceIn(0f, 1f)
            val i = y * w + x
            for (c in 0..4) {
                val s = if (k < 1f) sample(whole.planes[c], whole.w, whole.h, u, v) else 0f
                out.planes[c][i] = if (k > 0f) s * (1 - k) + k * sample(crop.planes[c], crop.w, crop.h, cu, cv) else s
            }
        }
        return out
    }

    fun sample(a: FloatArray, w: Int, h: Int, u: Float, v: Float): Float {
        val x = (u * w - 0.5f).coerceIn(0f, w - 1f); val y = (v * h - 0.5f).coerceIn(0f, h - 1f); val x0 = x.toInt(); val y0 = y.toInt()
        val x1 = min(x0 + 1, w - 1); val y1 = min(y0 + 1, h - 1); val fx = x - x0; val fy = y - y0
        return (a[y0 * w + x0] * (1 - fx) + a[y0 * w + x1] * fx) * (1 - fy) + (a[y1 * w + x0] * (1 - fx) + a[y1 * w + x1] * fx) * fy
    }

    /** Trung bình cửa sổ vuông bán kính [r], thời gian không phụ thuộc r. */
    fun box(a: FloatArray, w: Int, h: Int, r: Int): FloatArray {
        val t = FloatArray(a.size); val o = FloatArray(a.size); val k = 1f / (2 * r + 1)
        for (y in 0 until h) { var s = 0f; for (i in -r..r) s += a[y * w + i.coerceIn(0, w - 1)]
            for (x in 0 until w) { t[y * w + x] = s * k; s += a[y * w + min(x + r + 1, w - 1)] - a[y * w + max(x - r, 0)] } }
        for (x in 0 until w) { var s = 0f; for (i in -r..r) s += t[i.coerceIn(0, h - 1) * w + x]
            for (y in 0 until h) { o[y * w + x] = s * k; s += t[min(y + r + 1, h - 1) * w + x] - t[max(y - r, 0) * w + x] } }
        return o
    }

    /** Vùng quanh đầu để soi kỹ tóc; [aspect] là rộng chia cao của ảnh. */
    fun headBox(f: Face, aspect: Float): FloatArray {
        val xs = (0 until FaceMapper.POINTS).map { f.p[it * 3] }; val ys = (0 until FaceMapper.POINTS).map { f.p[it * 3 + 1] }
        val x0 = xs.min(); val x1 = xs.max(); val y0 = ys.min(); val y1 = ys.max(); val cx = (x0 + x1) / 2; val cy = (y0 + y1) / 2
        val s = max((x1 - x0) * aspect, y1 - y0) * 1.35f
        return floatArrayOf(max(0f, cx - s / aspect), max(0f, cy - s), min(1f, cx + s / aspect), min(1f, cy + s))
    }

    private fun b(v: Float) = (v.coerceIn(0f, 1f) * 255f).roundToInt().toByte()
    private fun direct(n: Int) = ByteBuffer.allocateDirect(n * 4).order(ByteOrder.nativeOrder())
}
