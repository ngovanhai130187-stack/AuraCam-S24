package vn.auracam.s24.ui

import org.json.JSONObject
import vn.auracam.s24.render.Frame
import vn.auracam.s24.vision.Keep

enum class VolumeKey(val label: String) { SHOOT("Chụp"), ZOOM("Zoom"), VOLUME("Âm lượng") }

/** Mọi lựa chọn trong Cài đặt và thanh công cụ. */
data class Options(
    val timer: Int = 0, val burst: Int = 1, val frame: Frame = Frame.FULL, val grid: Boolean = false, val level: Boolean = false, val volume: VolumeKey = VolumeKey.SHOOT,
    val keep: Keep = Keep.HELD, val longSide: Int = 4080, val jpeg: Int = 96, val original: Boolean = true,
    val stamp: Boolean = false, val stampText: String = "", val stampDate: Boolean = true, val openAfter: Boolean = false, val nightHint: Boolean = true,
) {
    fun toJson() = JSONObject().put("timer", timer).put("burst", burst).put("frame", frame.name).put("grid", grid).put("level", level).put("volume", volume.name).put("keep", keep.name).put("longSide", longSide).put("jpeg", jpeg)
        .put("original", original).put("stamp", stamp).put("stampText", stampText).put("stampDate", stampDate).put("openAfter", openAfter).put("nightHint", nightHint)

    companion object {
        fun fromJson(s: String?): Options = runCatching {
            val o = JSONObject(s!!); val d = Options()
            Options(o.optInt("timer"), o.optInt("burst", 1).coerceIn(1, 5), Frame.valueOf(o.optString("frame", d.frame.name)), o.optBoolean("grid"), o.optBoolean("level"), VolumeKey.valueOf(o.optString("volume", d.volume.name)),
                Keep.valueOf(o.optString("keep", d.keep.name)), o.optInt("longSide", d.longSide), o.optInt("jpeg", d.jpeg), o.optBoolean("original", true), o.optBoolean("stamp"), o.optString("stampText"), o.optBoolean("stampDate", true), o.optBoolean("openAfter"), o.optBoolean("nightHint", true))
        }.getOrDefault(Options())
    }
}

/** Bộ chỉnh do người dùng lưu lại. */
class Recipe(val name: String, val look: vn.auracam.s24.pipeline.Look)
