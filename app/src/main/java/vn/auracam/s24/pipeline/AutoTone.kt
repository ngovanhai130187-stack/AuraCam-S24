package vn.auracam.s24.pipeline

import vn.auracam.s24.scene.Pixels
import kotlin.math.ln
import kotlin.math.pow

/** Ảnh cần làm sáng bao nhiêu. [ev] nâng chung (nấc sáng), [lift] kéo riêng vùng tối 0..1. */
data class AutoTone(val ev: Float, val lift: Float) {
    fun toward(o: AutoTone, k: Float) = AutoTone(ev + (o.ev - ev) * k, lift + (o.lift - lift) * k)

    companion object {
        val NONE = AutoTone(0f, 0f)

        /** Đo từ biểu đồ sáng. Đèn hay màn hình tivi cháy sáng không kéo số đo lên, vì lấy trung vị chứ không lấy trung bình. */
        fun measure(img: Pixels): AutoTone {
            val n = img.w * img.h; val y = FloatArray(n) { img.linear(it % img.w, it / img.w).luma }.also { it.sort() }
            fun q(p: Float) = y[(p * (n - 1)).toInt()].pow(1 / 2.2f)
            val dark = q(0.25f); val mid = q(0.5f)
            val want = 0.48f // độ sáng cảm nhận của trung vị ở một tấm vừa sáng
            val ev = (2.2f * ln(want / mid.coerceAtLeast(0.04f)) / ln(2f)).coerceIn(-0.4f, 2.4f) 
            return AutoTone(if (ev < 0f) ev * 0.5f else ev, ((0.36f - dark) / 0.28f).coerceIn(0f, 1f))
        }
    }
}
