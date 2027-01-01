package vn.auracam.s24.pipeline

import org.json.JSONObject
import vn.auracam.s24.scene.Fx

/** Mọi thanh trượt. Phần lớn 0..1; nhóm [BIPOLAR] là -1..1, 0 là giữ nguyên. */
data class Look(
    val sceneId: String = "moonlit_lake",
    val realism: Float = 0.60f,
    val rim: Float = 0.55f,
    val blur: Float = 0.10f,
    val smooth: Float = 0.40f,
    val eyes: Float = 0.30f,
    val tone: Float = 0.35f,
    val jaw: Float = 0.15f,
    val sculpt: Float = 0.25f,
    val fx: Map<Fx, Float> = emptyMap(),
    val lut: String = "none",
    val lutAmount: Float = 0.6f,
    val grain: Float = 0.10f,
    /** Tự làm sáng ảnh thiếu sáng và khử nhiễu, trước khi ghép. */
    val auto: Float = 0.70f, val denoise: Float = 0.45f,
    val bright: Float = 0f, val contrast: Float = 0f, val shadows: Float = 0f, val highlights: Float = 0f, val warmth: Float = 0f, val vivid: Float = 0.10f,
    val clarity: Float = 0.25f, val sharp: Float = 0.40f, val vignette: Float = 0f,
) {
    /** Thanh "Làm đẹp" chung kéo cả nhóm theo tỉ lệ dễ nhìn. */
    fun withBeauty(v: Float) = copy(smooth = v, eyes = v * 0.75f, tone = v * 0.85f, jaw = v * 0.35f, sculpt = v * 0.6f)

    fun toJson(): JSONObject = JSONObject().put("scene", sceneId).put("lut", lut).put("fx", JSONObject().also { j -> fx.forEach { (k, v) -> j.put(k.key, v.toDouble()) } })
        .also { o -> NUMBERS.forEach { (k, get) -> o.put(k, get(this).toDouble()) } }

    /** Áp kiểu [o] nhưng giữ cảnh, hiệu ứng đang chọn; dùng cho các mẫu chỉnh nhanh. */
    fun styledLike(o: Look) = o.copy(sceneId = sceneId, fx = fx, blur = blur)

    companion object {
        const val NO_SCENE = "none"
        private val NUMBERS: List<Pair<String, (Look) -> Float>> = listOf("realism" to Look::realism, "rim" to Look::rim, "blur" to Look::blur, "smooth" to Look::smooth, "eyes" to Look::eyes, "tone" to Look::tone, "jaw" to Look::jaw,
            "sculpt" to Look::sculpt, "lutAmount" to Look::lutAmount, "grain" to Look::grain, "auto" to Look::auto, "denoise" to Look::denoise, "bright" to Look::bright, "contrast" to Look::contrast, "shadows" to Look::shadows,
            "highlights" to Look::highlights, "warmth" to Look::warmth, "vivid" to Look::vivid, "clarity" to Look::clarity, "sharp" to Look::sharp, "vignette" to Look::vignette)
        val BIPOLAR = setOf("bright", "contrast", "shadows", "highlights", "warmth", "vivid")

        /** Mẫu chỉnh nhanh có sẵn. */
        val STYLES: List<Pair<String, Look>> = Look().let { d -> listOf(
            "Mặc định" to d,
            "Trong trẻo" to d.copy(bright = 0.18f, clarity = 0.35f, vivid = 0.25f, lut = "crisp", lutAmount = 0.7f, sharp = 0.5f, grain = 0f),
            "Sắc nét" to d.copy(clarity = 0.65f, sharp = 0.75f, contrast = 0.20f, vivid = 0.20f, smooth = 0.20f, grain = 0f),
            "Đêm trăng" to d.copy(realism = 0.75f, rim = 0.8f, lut = "moon_blue", lutAmount = 0.6f, contrast = 0.12f, clarity = 0.35f, vignette = 0.25f),
            "Mơ màng" to d.copy(bright = 0.15f, contrast = -0.20f, clarity = 0f, sharp = 0.25f, smooth = 0.6f, eyes = 0.45f, lut = "pastel", lutAmount = 0.7f),
            "Điện ảnh" to d.copy(lut = "cinema", lutAmount = 0.75f, contrast = 0.15f, vignette = 0.35f, grain = 0.35f, rim = 0.65f),
            "Chân thật" to d.copy(smooth = 0.12f, eyes = 0.1f, tone = 0.1f, jaw = 0f, sculpt = 0.1f, realism = 0.75f, vivid = 0f, grain = 0.15f),
            "Xinh tươi" to d.copy(smooth = 0.65f, eyes = 0.55f, tone = 0.55f, jaw = 0.25f, sculpt = 0.35f, bright = 0.2f, warmth = 0.10f, lut = "rose_dusk", lutAmount = 0.4f),
        ) }

        fun fromJson(o: JSONObject): Look {
            val d = Look()
            fun n(k: String, v: Float) = o.optDouble(k, v.toDouble()).toFloat().let { if (it.isFinite()) it else v }.coerceIn(if (k in BIPOLAR) -1f else 0f, 1f)
            val fx = o.optJSONObject("fx") ?: JSONObject()
            return Look(o.getString("scene"), n("realism", d.realism), n("rim", d.rim), n("blur", d.blur), n("smooth", d.smooth), n("eyes", d.eyes), n("tone", d.tone), n("jaw", d.jaw), n("sculpt", d.sculpt),
                Fx.entries.filter { fx.has(it.key) }.associateWith { fx.getDouble(it.key).toFloat().coerceIn(0f, 1f) }, o.optString("lut", "none"), n("lutAmount", d.lutAmount), n("grain", d.grain), n("auto", d.auto), n("denoise", d.denoise),
                n("bright", d.bright), n("contrast", d.contrast), n("shadows", d.shadows), n("highlights", d.highlights), n("warmth", d.warmth), n("vivid", d.vivid), n("clarity", d.clarity), n("sharp", d.sharp), n("vignette", d.vignette))
        }
    }
}
