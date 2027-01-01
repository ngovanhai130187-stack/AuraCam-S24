package vn.auracam.s24.ui

import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.foundation.Canvas
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import vn.auracam.s24.render.Frame
import vn.auracam.s24.vision.Keep
import android.net.Uri
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import vn.auracam.s24.R
import vn.auracam.s24.camera.CameraState
import vn.auracam.s24.camera.ShotMode
import vn.auracam.s24.pipeline.Look
import vn.auracam.s24.render.Heat
import vn.auracam.s24.scene.Fx
import vn.auracam.s24.scene.Lut
import vn.auracam.s24.scene.ScenePack
import vn.auracam.s24.update.UpdateState
import kotlin.math.roundToInt

internal val Ink = Color(0xFF0B0D12); internal val Panel = Color(0xFF171A22); internal val Mist = Color(0xFF9AA3B5); internal val Moon = Color(0xFFE9EDF7); internal val Aura = Color(0xFFF2C879)

private enum class Tab(val label: String) { SCENE("Cảnh"), STYLE("Mẫu"), FX("Hiệu ứng"), COLOR("Màu"), BEAUTY("Làm đẹp"), LIGHT("Ánh sáng"), BLEND("Ghép nền") }

@Composable
fun CameraScreen(vm: CameraViewModel, onReview: () -> Unit, onSettings: () -> Unit) {
    val cam by vm.camera.state.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableStateOf(Tab.SCENE) }
    val addPack = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u: Uri? -> u?.let(vm::addPack) }
    val choose = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { u: Uri? -> u?.let(vm::useExisting) }

    Column(Modifier.fillMaxSize().background(Ink).statusBarsPadding().navigationBarsPadding()) {
        TopBar(vm, cam, onSettings)
        // Khung ngắm nhường chỗ cho bảng chỉnh: màn hình thấp thì khung nhỏ lại, bảng chỉnh không bao giờ bị ép.
        Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.TopCenter) {
            Viewfinder(vm, cam, Modifier.aspectRatio(3f / 4f))
            Tools(vm, cam)
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 4.dp, start = 8.dp, end = 8.dp)) {
            Tab.entries.forEach { t ->
                Text(t.label, Modifier.clip(CircleShape).clickable(role = Role.Tab) { tab = t }.semantics { selected = t == tab }.padding(horizontal = 13.dp, vertical = 9.dp),
                    color = if (t == tab) Aura else Mist, fontSize = 14.sp, fontWeight = if (t == tab) FontWeight.SemiBold else FontWeight.Normal)
            }
        }
        Box(Modifier.fillMaxWidth().height(128.dp), contentAlignment = Alignment.Center) {
            when (tab) {
                Tab.SCENE -> Scenes(vm) { addPack.launch(arrayOf("image/*", "video/*", "application/zip", "application/octet-stream")) }
                Tab.FX -> Effects(vm.look, vm::change)
                Tab.STYLE -> Styles(vm)
                Tab.COLOR -> Colors(vm)
                Tab.BEAUTY -> Beauty(vm.look, vm::change)
                Tab.LIGHT -> LightAndDetail(vm.look, vm::change)
                Tab.BLEND -> Blend(vm.look, vm::change)
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            val last = vm.last
            Box(Modifier.size(54.dp).clip(CircleShape).background(Panel).clickable { if (last != null) onReview() else choose.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
                .semantics { contentDescription = if (last != null) "Xem ảnh vừa chụp" else "Chọn ảnh có sẵn"; role = Role.Button }, contentAlignment = Alignment.Center) {
                if (last != null) Image(last.after.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                else Icon(painterResource(R.drawable.ic_add), null, Modifier.size(22.dp), tint = Mist)
                if (vm.working > 0) CircularProgressIndicator(Modifier.fillMaxSize(), color = Aura, strokeWidth = 3.dp)
            }
            Shutter(cam.ready && !vm.shooting, vm.countdown > 0, vm::shoot)
            RoundButton(R.drawable.ic_photos, "Ghép ảnh có sẵn trong máy", 46, back = Panel) { choose.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
            RoundButton(R.drawable.ic_flip, if (cam.front) "Chuyển sang camera sau" else "Chuyển sang camera trước", 54) { vm.camera.flip() }
        }
    }
}

@Composable
private fun TopBar(vm: CameraViewModel, cam: CameraState, onSettings: () -> Unit) {
    Row(Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (cam.hasFlash) RoundButton(R.drawable.ic_flash, if (cam.flash) "Tắt đèn flash" else "Bật đèn flash", 44, if (cam.flash) Aura else Moon, Color.Transparent) { vm.camera.setFlash(!cam.flash) }
        Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            if (cam.modes.size > 1) cam.modes.forEach { m -> Chip(m.label, m == cam.mode) { vm.camera.setMode(m) } }
            if (cam.canFast) Chip("60 hình/s", cam.fast) { vm.camera.setFast(!cam.fast) }
        }
        val update = vm.updater.state
        Box {
            RoundButton(R.drawable.ic_gear, if (update is UpdateState.Ready) "Cài đặt, có bản mới" else "Cài đặt", 44, Moon, Color.Transparent, onSettings)
            if (update is UpdateState.Ready || update is UpdateState.Failed && update.version != null) Box(Modifier.align(Alignment.TopEnd).padding(8.dp).size(9.dp).clip(CircleShape).background(Aura))
        }
    }
}

/** Hàng công cụ nhanh. Bấm để đổi sang lựa chọn kế tiếp. */
@Composable
private fun Tools(vm: CameraViewModel, cam: CameraState) {
    val o = vm.options; val l = vm.look
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        fun <T> next(all: List<T>, now: T) = all[(all.indexOf(now) + 1) % all.size]
        Tool(R.drawable.ic_timer, if (o.timer == 0) "Hẹn giờ" else "${o.timer} giây", o.timer > 0) { vm.set(o.copy(timer = next(listOf(0, 3, 5, 10), o.timer))) }
        Tool(R.drawable.ic_frame, o.frame.label, o.frame != Frame.FULL) { vm.set(o.copy(frame = next(Frame.entries, o.frame))) }
        Tool(R.drawable.ic_grid, "Lưới", o.grid) { vm.set(o.copy(grid = !o.grid)) }
        Tool(null, if (l.auto > 0f) "Tự sáng: bật" else "Tự sáng: tắt", l.auto > 0f) { vm.change(l.copy(auto = if (l.auto > 0f) 0f else 0.7f)) }
        Tool(null, when (o.keep) { Keep.PERSON -> "Chỉ người"; Keep.HELD -> "Người + đồ"; Keep.ANY -> "Mọi vật" }, o.keep != Keep.HELD) { vm.set(o.copy(keep = next(Keep.entries, o.keep))) }
        Tool(null, if (o.burst == 1) "Chụp 1 tấm" else "Chụp liền ${o.burst}", o.burst > 1) { vm.set(o.copy(burst = next(listOf(1, 3, 5), o.burst))) }
        Tool(null, "Cân bằng", o.level) { vm.set(o.copy(level = !o.level)) }
    }
}

@Composable
private fun Tool(icon: Int?, label: String, on: Boolean, onClick: () -> Unit) {
    Row(Modifier.height(36.dp).clip(CircleShape).background(if (on) Color(0xD03A3222) else Color(0xB0171A22)).clickable(role = Role.Button, onClick = onClick).semantics { selected = on }.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) { Icon(painterResource(icon), null, Modifier.size(18.dp), tint = if (on) Aura else Moon); Spacer(Modifier.width(6.dp)) }
        Text(label, color = if (on) Aura else Moon, fontSize = 12.sp, maxLines = 1)
    }
}

/** Lưới 1/3 và phần sẽ bị cắt khi lưu theo tỉ lệ khác. */
@Composable
private fun Guides(o: Options) = Canvas(Modifier.fillMaxSize()) {
    val r = o.frame.ratio; val w = if (r == null) size.width else minOf(size.width, size.height * r); val h = if (r == null) size.height else minOf(size.height, size.width / r); val x = (size.width - w) / 2; val y = (size.height - h) / 2
    if (x > 0) { drawRect(Color(0xA8000000), size = Size(x, size.height)); drawRect(Color(0xA8000000), Offset(x + w, 0f), Size(x, size.height)) }
    if (y > 0) { drawRect(Color(0xA8000000), size = Size(size.width, y)); drawRect(Color(0xA8000000), Offset(0f, y + h), Size(size.width, y)) }
    if (o.grid) for (i in 1..2) { drawLine(Color(0x70FFFFFF), Offset(x + w * i / 3, y), Offset(x + w * i / 3, y + h), 1.dp.toPx()); drawLine(Color(0x70FFFFFF), Offset(x, y + h * i / 3), Offset(x + w, y + h * i / 3), 1.dp.toPx()) }
}

/** Vạch ngang giữa khung, đổi màu khi máy thẳng. */
@Composable
private fun Level() {
    val context = LocalContext.current; var tilt by remember { mutableFloatStateOf(0f) }
    DisposableEffect(Unit) {
        val m = context.getSystemService(SensorManager::class.java)
        val l = object : SensorEventListener {
            override fun onSensorChanged(e: SensorEvent) { if (kotlin.math.hypot(e.values[0], e.values[1]) > 3f) { val a = Math.toDegrees(kotlin.math.atan2(e.values[0], e.values[1]).toDouble()).toFloat(); tilt += (a - tilt) * 0.2f } }
            override fun onAccuracyChanged(s: Sensor?, a: Int) = Unit
        }
        m.getDefaultSensor(Sensor.TYPE_GRAVITY)?.let { m.registerListener(l, it, SensorManager.SENSOR_DELAY_UI) }; onDispose { m.unregisterListener(l) }
    }
    val flat = kotlin.math.abs(tilt) < 1f
    Box(Modifier.width(130.dp).height(2.dp).graphicsLayer { rotationZ = tilt }.background(if (flat) Aura else Color(0xB0FFFFFF)))
}

@Composable
private fun Viewfinder(vm: CameraViewModel, cam: CameraState, modifier: Modifier) {
    val view = LocalView.current; val now by rememberUpdatedState(cam)
    var focus by remember { mutableStateOf<Offset?>(null) }; var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(tick, cam.locked) { if (!cam.locked) { delay(3500); focus = null } }
    BoxWithConstraints(modifier.clip(RoundedCornerShape(4.dp))) {
        val wide = maxWidth; val px = with(LocalDensity.current) { wide.toPx() }
        AndroidView({ c ->
            SurfaceView(c).apply {
                holder.addCallback(object : SurfaceHolder.Callback {
                    override fun surfaceCreated(h: SurfaceHolder) = Unit
                    override fun surfaceChanged(h: SurfaceHolder, f: Int, w: Int, hh: Int) = vm.renderer.attach(h.surface, w, hh)
                    override fun surfaceDestroyed(h: SurfaceHolder) = vm.renderer.detach()
                })
            }
        }, Modifier.fillMaxSize().semantics { contentDescription = "Khung ngắm. Chạm để lấy nét, giữ để khóa nét và phơi sáng." }
            .pointerInput(Unit) { detectTransformGestures { _, _, zoom, _ -> if (zoom != 1f) vm.camera.setZoom(now.zoom * zoom) } }
            .pointerInput(Unit) {
                fun aim(o: Offset, lock: Boolean) { focus = o; tick++; vm.camera.focus(o.x / size.width, o.y / size.height, view.display ?: return, lock) }
                detectTapGestures(onLongPress = { aim(it, true) }, onTap = { if (now.locked) { vm.camera.unlock(); focus = null } else aim(it, false) })
            })

        focus?.let { f ->
            val d = LocalDensity.current; val x = with(d) { f.x.toDp() }; val y = with(d) { f.y.toDp() }
            Box(Modifier.offset(x - 34.dp, y - 34.dp).size(68.dp).border(1.5.dp, if (cam.locked) Aura else Moon, CircleShape))
            if (cam.exposureRange.last > cam.exposureRange.first) Column(Modifier.offset((x - 90.dp).coerceIn(8.dp, wide - 188.dp), y + 38.dp).width(180.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                val ev = cam.exposure * cam.exposureStep
                Text((if (cam.locked) "Đã khóa · " else "") + "%+.1f EV".format(ev), color = if (cam.locked) Aura else Moon, fontSize = 12.sp)
                Slider(cam.exposure.toFloat(), { vm.camera.setExposure(it.roundToInt()); tick++ }, valueRange = cam.exposureRange.first.toFloat()..cam.exposureRange.last.toFloat(), colors = sliderColors())
            }
        }

        val note = when {
            !cam.ready -> "Đang mở máy ảnh…"
            vm.heat == Heat.HOT -> "Máy đang nóng, khung xem trước chạy nhẹ lại"
            !vm.status.person && vm.status.fps > 0 && vm.look.sceneId != Look.NO_SCENE -> if (vm.options.keep == Keep.ANY) "Vật được tách sau khi chụp" else "Đưa người vào khung để ghép cảnh"
            else -> null
        }
        AnimatedVisibility(note != null, Modifier.align(Alignment.TopCenter).padding(top = 54.dp, start = 12.dp, end = 12.dp), enter = fadeIn(), exit = fadeOut()) {
            Text(note.orEmpty(), Modifier.clip(CircleShape).background(Color(0xB0000000)).padding(horizontal = 14.dp, vertical = 7.dp), color = Moon, fontSize = 13.sp)
        }

        Guides(vm.options)
        if (vm.options.level) Box(Modifier.align(Alignment.Center)) { Level() }
        if (vm.countdown > 0) Text("${vm.countdown}", Modifier.align(Alignment.Center), color = Moon, fontSize = 110.sp, fontWeight = FontWeight.Light)
        if (vm.options.nightHint && vm.status.dark && note == null && cam.mode == ShotMode.STANDARD && ShotMode.NIGHT in cam.modes)
            Text("Thiếu sáng · chạm để bật chụp Đêm", Modifier.align(Alignment.TopCenter).padding(top = 54.dp, start = 12.dp, end = 12.dp).clip(CircleShape).background(Color(0xD0F2C879)).clickable { vm.camera.setMode(ShotMode.NIGHT) }.padding(horizontal = 14.dp, vertical = 8.dp), color = Ink, fontSize = 13.sp)
        if (vm.split > 0f) SplitHandle(vm.split, px) { vm.compare(it) }

        Row(Modifier.align(Alignment.BottomCenter).padding(10.dp).clip(CircleShape).background(Color(0x80000000)).padding(3.dp)) {
            cam.lenses.forEach { z ->
                val on = z == cam.lenses.minByOrNull { kotlin.math.abs(it - cam.zoom) }
                Box(Modifier.size(40.dp).clip(CircleShape).background(if (on) Color(0x50FFFFFF) else Color.Transparent).clickable(role = Role.Button) { vm.camera.setZoom(z) }.semantics { selected = on }, contentAlignment = Alignment.Center) {
                    Text((if (on) cam.zoom else z).let { if (it % 1f < 0.05f) "${it.roundToInt()}×" else "%.1f×".format(it) }, color = if (on) Aura else Moon, fontSize = 12.sp, maxLines = 1)
                }
            }
        }
        Box(Modifier.align(Alignment.BottomEnd).padding(10.dp)) { RoundButton(R.drawable.ic_split, "So sánh trước và sau", 46, if (vm.split > 0f) Aura else Moon, Color(0x80000000)) { vm.compare(if (vm.split > 0f) 0f else 0.5f) } }
    }
}

/** Vạch kéo so sánh: trái là ảnh gốc, phải là ảnh đã ghép. */
@Composable
internal fun SplitHandle(at: Float, width: Float, onMove: (Float) -> Unit) {
    val d = LocalDensity.current; val now by rememberUpdatedState(at)
    Box(Modifier.fillMaxSize()) {
        Text("Trước", Modifier.padding(start = 12.dp, top = 52.dp), color = Moon, fontSize = 12.sp); Text("Sau", Modifier.align(Alignment.TopEnd).padding(end = 12.dp, top = 52.dp), color = Moon, fontSize = 12.sp)
        Box(Modifier.offset(with(d) { (at * width).toDp() } - 24.dp).width(48.dp).fillMaxHeight().pointerInput(width) { detectHorizontalDragGestures { c, x -> c.consume(); onMove((now + x / width).coerceIn(0.03f, 0.97f)) } }
            .semantics { contentDescription = "Vạch so sánh, kéo sang hai bên" }, contentAlignment = Alignment.Center) {
            Box(Modifier.width(2.dp).fillMaxHeight().background(Moon)); Box(Modifier.size(34.dp).clip(CircleShape).background(Moon), contentAlignment = Alignment.Center) { Icon(painterResource(R.drawable.ic_split), null, Modifier.size(20.dp), tint = Ink) }
        }
    }
}

@Composable
private fun Scenes(vm: CameraViewModel, onAdd: () -> Unit) {
    LazyRow(Modifier.fillMaxWidth(), contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        item { Tile("Nền thật", vm.look.sceneId == Look.NO_SCENE, { vm.pick(null) }) { Box(Modifier.fillMaxSize().background(Panel)) } }
        items(vm.scenes, key = { it.id }) { p ->
            val pic by produceState<android.graphics.Bitmap?>(null, p.id) { value = vm.thumbnail(p) }
            Tile(p.name, vm.look.sceneId == p.id, { vm.pick(p) }) { pic?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) } }
        }
        item { Tile("Thêm cảnh", false, onAdd) { Box(Modifier.fillMaxSize().background(Panel), contentAlignment = Alignment.Center) { Icon(painterResource(R.drawable.ic_add), null, Modifier.size(24.dp), tint = Mist) } } }
    }
}

@Composable
private fun Tile(label: String, on: Boolean, onClick: () -> Unit, picture: @Composable () -> Unit) {
    Column(Modifier.width(74.dp).clickable(role = Role.Button, onClick = onClick).semantics { selected = on }, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(74.dp, 88.dp).clip(RoundedCornerShape(12.dp)).background(Panel).border(if (on) 2.dp else 0.dp, if (on) Aura else Color.Transparent, RoundedCornerShape(12.dp))) { picture() }
        Text(label, Modifier.padding(top = 5.dp), color = if (on) Aura else Mist, fontSize = 11.sp, lineHeight = 13.sp, maxLines = 2, textAlign = TextAlign.Center, overflow = TextOverflow.Ellipsis)
    }
}

/** Một thanh trượt dùng chung cho nhiều thông số: chọn thông số ở hàng trên, kéo ở dưới. */
private class Param(val label: String, val value: Float, val both: Boolean = false, val set: (Float) -> Look)

@Composable
private fun ParamStrip(params: List<Param>, onChange: (Look) -> Unit, showZero: Boolean = false) {
    var i by rememberSaveable(params.size) { mutableIntStateOf(0) }; val p = params[i.coerceIn(params.indices)]
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp)) {
            params.forEachIndexed { k, q -> Chip(q.label, k == i, mark = showZero && q.value > 0f || q.both && q.value != 0f) { i = k } }
        }
        Row(Modifier.padding(horizontal = 24.dp), verticalAlignment = Alignment.CenterVertically) {
            Slider(p.value, { onChange(p.set(if (p.both && kotlin.math.abs(it) < 0.04f) 0f else it)) }, Modifier.weight(1f).semantics { contentDescription = p.label }, valueRange = if (p.both) -1f..1f else 0f..1f, colors = sliderColors())
            Text("${(p.value * 100).roundToInt()}", Modifier.width(44.dp), color = Moon, fontSize = 14.sp, textAlign = TextAlign.End)
        }
    }
}

@Composable
private fun Effects(l: Look, onChange: (Look) -> Unit) = ParamStrip(Fx.entries.map { f -> Param(f.label, l.fx[f] ?: 0f) { v -> l.copy(fx = if (v <= 0.01f) l.fx - f else l.fx + (f to v)) } }, onChange, showZero = true)

@Composable
private fun Styles(vm: CameraViewModel) {
    var naming by remember { mutableStateOf(false) }; var removing by remember { mutableStateOf<Recipe?>(null) }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp)) { Look.STYLES.forEach { (n, l) -> val v = vm.look.styledLike(l); Chip(n, v == vm.look) { vm.change(v) } } }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Chip("+ Lưu mẫu của tôi", false) { naming = true }
            vm.recipes.forEach { r ->
                val v = vm.look.styledLike(r.look); Chip(r.name, v == vm.look) { vm.change(v) }
                Box(Modifier.size(32.dp).clip(CircleShape).clickable { removing = r }.semantics { contentDescription = "Xóa mẫu ${r.name}" }, contentAlignment = Alignment.Center) { Icon(painterResource(R.drawable.ic_close), null, Modifier.size(14.dp), tint = Mist) }
            }
        }
    }
    if (naming) {
        var name by remember { mutableStateOf("") }
        AlertDialog({ naming = false }, { TextButton({ vm.saveRecipe(name.trim()); naming = false }, enabled = name.isNotBlank()) { Text("Lưu") } }, dismissButton = { TextButton({ naming = false }) { Text("Hủy") } },
            title = { Text("Lưu mẫu chỉnh") }, text = { OutlinedTextField(name, { name = it.take(20) }, label = { Text("Tên mẫu") }, singleLine = true) })
    }
    removing?.let { r -> AlertDialog({ removing = null }, { TextButton({ vm.deleteRecipe(r); removing = null }) { Text("Xóa mẫu") } }, dismissButton = { TextButton({ removing = null }) { Text("Giữ lại") } }, title = { Text("Xóa mẫu “${r.name}”?") }) }
}

@Composable
private fun Colors(vm: CameraViewModel) {
    val l = vm.look; val own = vm.scene?.lut?.takeIf { it !in Lut.BUILTIN }
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        LazyRow(Modifier.fillMaxWidth(), contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(Lut.BUILTIN.toList() + listOfNotNull(own?.let { it to "Của gói" }), key = { it.first }) { (k, name) ->
                val pic by produceState<android.graphics.Bitmap?>(null, k, l.sceneId) { value = vm.swatch(k, vm.scene) }
                Column(Modifier.width(62.dp).clickable(role = Role.Button) { vm.change(l.copy(lut = k, lutAmount = if (k == "noir") 1f else if (l.lut == "noir" || l.lut == "none") 0.7f else l.lutAmount)) }.semantics { selected = l.lut == k }, horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.size(62.dp, 58.dp).clip(RoundedCornerShape(10.dp)).background(Panel).border(if (l.lut == k) 2.dp else 0.dp, if (l.lut == k) Aura else Color.Transparent, RoundedCornerShape(10.dp))) { pic?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) } }
                    Text(name, color = if (l.lut == k) Aura else Mist, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        Row(Modifier.padding(horizontal = 24.dp), verticalAlignment = Alignment.CenterVertically) {
            Slider(l.lutAmount, { vm.change(l.copy(lutAmount = it)) }, Modifier.weight(1f).semantics { contentDescription = "Độ đậm màu" }, enabled = l.lut != "none", colors = sliderColors())
            Text("${(l.lutAmount * 100).roundToInt()}", Modifier.width(44.dp), color = if (l.lut == "none") Mist else Moon, fontSize = 14.sp, textAlign = TextAlign.End)
        }
    }
}

@Composable
private fun Beauty(l: Look, onChange: (Look) -> Unit) = ParamStrip(listOf(
    Param("Tất cả", l.smooth, set = l::withBeauty), Param("Mịn da", l.smooth) { l.copy(smooth = it) }, Param("Sáng mắt", l.eyes) { l.copy(eyes = it) }, Param("Đều màu da", l.tone) { l.copy(tone = it) },
    Param("Thon hàm", l.jaw) { l.copy(jaw = it) }, Param("Khối mặt", l.sculpt) { l.copy(sculpt = it) },
), onChange)

@Composable
private fun LightAndDetail(l: Look, onChange: (Look) -> Unit) = ParamStrip(listOf(
    Param("Tự làm sáng", l.auto) { l.copy(auto = it) }, Param("Độ sáng", l.bright, true) { l.copy(bright = it) }, Param("Tương phản", l.contrast, true) { l.copy(contrast = it) },
    Param("Vùng tối", l.shadows, true) { l.copy(shadows = it) }, Param("Vùng sáng", l.highlights, true) { l.copy(highlights = it) }, Param("Ấm lạnh", l.warmth, true) { l.copy(warmth = it) }, Param("Độ rực", l.vivid, true) { l.copy(vivid = it) },
    Param("Độ nét", l.sharp) { l.copy(sharp = it) }, Param("Độ trong", l.clarity) { l.copy(clarity = it) }, Param("Khử nhiễu", l.denoise) { l.copy(denoise = it) }, Param("Tối góc", l.vignette) { l.copy(vignette = it) }, Param("Hạt phim", l.grain) { l.copy(grain = it) },
), onChange)

@Composable
private fun Blend(l: Look, onChange: (Look) -> Unit) = ParamStrip(listOf(
    Param("Hòa trộn", l.realism) { l.copy(realism = it) }, Param("Viền sáng", l.rim) { l.copy(rim = it) }, Param("Xóa phông nền", l.blur) { l.copy(blur = it) },
), onChange)

@Composable
private fun Shutter(enabled: Boolean, counting: Boolean, onClick: () -> Unit) {
    Box(Modifier.size(78.dp).border(3.dp, if (enabled) Moon else Mist, CircleShape).padding(7.dp).clip(CircleShape).background(if (enabled) Moon else Mist).clickable(enabled, role = Role.Button, onClick = onClick).semantics { contentDescription = if (counting) "Hủy hẹn giờ" else "Chụp" }, contentAlignment = Alignment.Center) { if (counting) Box(Modifier.size(26.dp).clip(RoundedCornerShape(5.dp)).background(Ink)) }
}

@Composable
internal fun Chip(label: String, on: Boolean, mark: Boolean = false, onClick: () -> Unit) {
    Row(Modifier.padding(horizontal = 3.dp).height(40.dp).clip(CircleShape).background(if (on) Color(0x33F2C879) else Color.Transparent).clickable(role = Role.Button, onClick = onClick).semantics { selected = on }.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = if (on) Aura else Moon, fontSize = 13.sp, maxLines = 1)
        if (mark) { Spacer(Modifier.width(6.dp)); Box(Modifier.size(5.dp).clip(CircleShape).background(Aura)) }
    }
}

@Composable
internal fun RoundButton(icon: Int, label: String, size: Int, tint: Color = Moon, back: Color = Panel, onClick: () -> Unit) {
    Box(Modifier.size(size.dp).clip(CircleShape).background(back).clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = label }, contentAlignment = Alignment.Center) { Icon(painterResource(icon), null, Modifier.size(24.dp), tint = tint) }
}

@Composable
internal fun sliderColors() = SliderDefaults.colors(thumbColor = Moon, activeTrackColor = Aura, inactiveTrackColor = Color(0xFF333947), disabledThumbColor = Mist, disabledActiveTrackColor = Color(0xFF4A5060), disabledInactiveTrackColor = Color(0xFF2A2F3A))
