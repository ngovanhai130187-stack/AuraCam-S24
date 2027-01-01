package vn.auracam.s24.ui

import android.graphics.ImageDecoder
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.produceState
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import vn.auracam.s24.render.Frame
import vn.auracam.s24.render.PhotoResult
import vn.auracam.s24.storage.PackRepository
import vn.auracam.s24.vision.Keep
import vn.auracam.s24.vision.Stroke
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import vn.auracam.s24.R
import vn.auracam.s24.scene.ScenePack
import vn.auracam.s24.update.UpdateState
import kotlin.math.roundToInt

@Composable
fun ReviewScreen(vm: CameraViewModel, onBack: () -> Unit) {
    val r = vm.last ?: return; val context = LocalContext.current; var at by remember { mutableFloatStateOf(0f) }; var editing by remember { mutableStateOf(false) }; var deleting by remember { mutableStateOf(false) }
    BackHandler { if (editing) editing = false else onBack() }
    if (editing) { RetouchScreen(vm, r) { editing = false }; return }
    Column(Modifier.fillMaxSize().background(Ink).statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            RoundButton(R.drawable.ic_close, "Đóng", 44, back = Ink, onClick = onBack); Spacer(Modifier.weight(1f))
            Text("${r.w} × ${r.h}", color = Mist, fontSize = 13.sp); TextButton({ deleting = true }, enabled = vm.working == 0) { Text("Xóa", color = Moon) }
        }
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            BoxWithConstraints(Modifier.aspectRatio(r.w / r.h.toFloat())) {
                val px = with(LocalDensity.current) { maxWidth.toPx() }
                Image(r.after.asImageBitmap(), "Ảnh đã ghép", Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
                if (at > 0f) {
                    Image(r.before.asImageBitmap(), null, Modifier.fillMaxSize().drawWithContent { clipRect(right = size.width * at) { this@drawWithContent.drawContent() } }, contentScale = ContentScale.FillBounds)
                    SplitHandle(at, px) { at = it }
                }
            }
            if (vm.working > 0) Busy()
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Action(R.drawable.ic_split, "Trước / sau") { at = if (at > 0f) 0f else 0.5f }
            Action(R.drawable.ic_brush, "Sửa viền") { if (vm.working == 0) editing = true }
            vm.scenes.forEach { p -> Chip(p.name, r.job.pack?.id == p.id) { if (vm.working == 0) { vm.pick(p); vm.redo(r.job.strokes) } } }
        }
        Text("Đổi cảnh hay sửa viền sẽ thay ảnh đã ghép trong DCIM/AuraCam." + if (r.original != null) " Ảnh gốc vẫn giữ nguyên." else "", Modifier.padding(horizontal = 20.dp, vertical = 4.dp), color = Mist, fontSize = 12.sp)
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton({
                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(r.composite, "image/jpeg").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)) }.onFailure { vm.say("Máy chưa có ứng dụng xem ảnh.") }
            }, Modifier.weight(1f)) { Text("Mở thư viện", color = Moon) }
            Button({
                context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("image/jpeg").putExtra(Intent.EXTRA_STREAM, r.composite).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null))
            }, Modifier.weight(1f), colors = ButtonDefaults.buttonColors(Aura, Ink)) { Text("Chia sẻ") }
        }
    }
    if (deleting) AlertDialog({ deleting = false }, { TextButton({ deleting = false; vm.deleteLast(); onBack() }) { Text("Xóa ảnh") } }, dismissButton = { TextButton({ deleting = false }) { Text("Giữ lại") } },
        title = { Text("Xóa ảnh đã ghép?") }, text = { Text(if (r.original != null) "Ảnh gốc vẫn còn trong thư viện." else "Tấm này không lưu ảnh gốc nên không lấy lại được.") })
}

@Composable
private fun Busy() = Row(Modifier.clip(RoundedCornerShape(50)).background(Color(0xD0000000)).padding(horizontal = 18.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) { CircularProgressIndicator(Modifier.size(20.dp), color = Aura, strokeWidth = 2.dp); Text("Đang ghép lại…", Modifier.padding(start = 12.dp), color = Moon, fontSize = 14.sp) }

@Composable
private fun Action(icon: Int, label: String, on: Boolean = false, onClick: () -> Unit) = Row(Modifier.height(40.dp).clip(RoundedCornerShape(50)).background(if (on) Color(0x33F2C879) else Panel).clickable(role = Role.Button, onClick = onClick).semantics { selected = on }.padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
    Icon(painterResource(icon), null, Modifier.size(18.dp), tint = if (on) Aura else Moon); Text(label, Modifier.padding(start = 7.dp), color = if (on) Aura else Moon, fontSize = 13.sp)
}

/** Tô bằng ngón tay: Giữ lại phần bị mất, Xóa phần thừa. Máy tự bám viền theo ảnh gốc. */
@Composable
private fun RetouchScreen(vm: CameraViewModel, r: PhotoResult, onBack: () -> Unit) {
    val strokes = remember { mutableStateListOf<Stroke>().apply { addAll(r.job.strokes) } }; val drawing = remember { mutableStateListOf<Offset>() }
    var add by remember { mutableStateOf(true) }; var radius by remember { mutableFloatStateOf(0.045f) }; var sentAt by remember { mutableStateOf<PhotoResult?>(null) }; var source by remember { mutableStateOf(true) }
    // Ảnh lưu có thể đã cắt theo tỉ lệ; nét cọ thì tính trên cả khung máy ảnh.
    val whole by produceState<android.graphics.Bitmap?>(null, r.job.file) { value = withContext(Dispatchers.IO) { runCatching { PackRepository.decode(ImageDecoder.createSource(r.job.file), 1600) }.getOrNull() } }
    LaunchedEffect(r) { if (sentAt != null && sentAt !== r) { sentAt = null; source = false } }
    Column(Modifier.fillMaxSize().background(Ink).statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            RoundButton(R.drawable.ic_close, "Đóng", 44, back = Ink, onClick = onBack); Text("Sửa viền", Modifier.weight(1f).padding(start = 8.dp), color = Moon, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            RoundButton(R.drawable.ic_undo, "Bỏ nét vừa tô", 44, if (strokes.isEmpty()) Mist else Moon, Ink) { strokes.removeLastOrNull(); source = true }
        }
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            val b = whole
            if (!source) Image(r.after.asImageBitmap(), "Kết quả", Modifier.fillMaxSize().clickable { source = true }, contentScale = ContentScale.Fit)
            else if (b != null) Box(Modifier.aspectRatio(b.width / b.height.toFloat())) {
                Image(b.asImageBitmap(), "Ảnh gốc để tô", Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
                Canvas(Modifier.fillMaxSize().pointerInput(add, radius) {
                    fun at(o: Offset) = Offset((o.x / size.width).coerceIn(0f, 1f), (o.y / size.height).coerceIn(0f, 1f))
                    awaitEachGesture {
                        val d = awaitFirstDown(); d.consume(); drawing.clear(); drawing.add(at(d.position))
                        drag(d.id) { c -> c.consume(); drawing.add(at(c.position)) }
                        strokes.add(Stroke(FloatArray(drawing.size * 2) { i -> drawing[i / 2].let { o -> if (i % 2 == 0) o.x else o.y } }, radius, add)); drawing.clear()
                    }
                }) {
                    fun line(n: Int, rad: Float, plus: Boolean, x: (Int) -> Float, y: (Int) -> Float) {
                        val w = rad * 2 * minOf(size.width, size.height); val c = if (plus) Color(0x8034D399) else Color(0x80F87171); val path = Path().apply { moveTo(x(0) * size.width, y(0) * size.height); for (i in 1 until n) lineTo(x(i) * size.width, y(i) * size.height); if (n == 1) lineTo(x(0) * size.width + 0.1f, y(0) * size.height) }
                        drawPath(path, c, style = androidx.compose.ui.graphics.drawscope.Stroke(w, cap = StrokeCap.Round, join = StrokeJoin.Round))
                    }
                    strokes.forEach { s -> line(s.points.size / 2, s.radius, s.add, { s.points[it * 2] }, { s.points[it * 2 + 1] }) }
                    if (drawing.isNotEmpty()) line(drawing.size, radius, add, { drawing[it].x }, { drawing[it].y })
                }
            }
            if (vm.working > 0) Busy()
        }
        Text(if (source) "Tô xanh lên phần cần giữ, tô đỏ lên phần cần bỏ. Không cần tô sát viền." else "Chạm vào ảnh để tô tiếp.", Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp), color = Mist, fontSize = 13.sp)
        Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Action(R.drawable.ic_add, "Giữ lại", add) { add = true; source = true }; Action(R.drawable.ic_close, "Xóa bớt", !add) { add = false; source = true }
            Text("Cỡ cọ", Modifier.padding(start = 6.dp), color = Mist, fontSize = 13.sp); Slider(radius, { radius = it }, Modifier.weight(1f).semantics { contentDescription = "Cỡ cọ" }, valueRange = 0.012f..0.12f, colors = sliderColors())
        }
        Button({ sentAt = r; vm.redo(strokes.toList(), r.job.look, r.job.pack) }, Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp), enabled = vm.working == 0 && (strokes.isNotEmpty() || r.job.strokes.isNotEmpty()), colors = ButtonDefaults.buttonColors(Aura, Ink)) { Text("Ghép lại") }
    }
}

@Composable
fun SettingsScreen(vm: CameraViewModel, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    var exporting by remember { mutableStateOf<ScenePack?>(null) }; var deleting by remember { mutableStateOf<ScenePack?>(null) }; var resetting by remember { mutableStateOf(false) }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { u -> val p = exporting; exporting = null; if (u != null && p != null) vm.exportPack(p, u) }
    val add = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u -> if (u != null) { vm.addPack(u); onBack() } }
    val choose = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { u -> if (u != null) { vm.useExisting(u); onBack() } }
    val o = vm.options; val cam by vm.camera.state.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize().background(Ink).statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            RoundButton(R.drawable.ic_close, "Đóng", 44, back = Ink, onClick = onBack); Text("Cài đặt", Modifier.padding(start = 8.dp), color = Moon, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
        }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp).imePadding(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            UpdateCard(vm)
            Section("Máy ảnh") {
                if (cam.modes.size > 1) Choice("Kiểu chụp", if (cam.vendor) "Đang dùng bộ xử lý ảnh của hãng máy." else null, cam.modes, cam.mode, { it.label }) { vm.camera.setMode(it) }
                Choice("Hẹn giờ", null, listOf(0, 3, 5, 10), o.timer, { if (it == 0) "Tắt" else "$it giây" }) { vm.set(o.copy(timer = it)) }
                Choice("Chụp liền", "Số tấm cho mỗi lần bấm.", listOf(1, 3, 5), o.burst, { "$it tấm" }) { vm.set(o.copy(burst = it)) }
                Choice("Khung ảnh", "Phần bị cắt được phủ tối trên khung ngắm.", Frame.entries, o.frame, { it.label }) { vm.set(o.copy(frame = it)) }
                Choice("Phím âm lượng", null, VolumeKey.entries, o.volume, { it.label }) { vm.set(o.copy(volume = it)) }
                Toggle("Lưới bố cục", null, o.grid) { vm.set(o.copy(grid = it)) }
                Toggle("Thước cân bằng", "Vạch giữa khung đổi sang vàng khi máy thẳng.", o.level) { vm.set(o.copy(level = it)) }
                Toggle("Nhắc chụp Đêm khi thiếu sáng", null, o.nightHint) { vm.set(o.copy(nightHint = it)) }
                if (cam.canFast) Toggle("Khung ngắm 60 hình/giây", "Mượt hơn nhưng nóng máy và hao pin hơn.", cam.fast) { vm.camera.setFast(it) }
            }
            Section("Tách nền") { Choice("Giữ lại", o.keep.note, Keep.entries, o.keep, { it.label }) { vm.set(o.copy(keep = it)) } }
            Section("Chất lượng ảnh") {
                Choice("Độ phân giải", "Mức thấp ghép nhanh hơn và mát máy hơn.", listOf(4080, 3072, 2048), o.longSide, { when (it) { 4080 -> "12 MP"; 3072 -> "7 MP"; else -> "3 MP" } }) { vm.set(o.copy(longSide = it)) }
                Choice("Nén JPG", null, listOf(90, 96, 100), o.jpeg, { when (it) { 90 -> "Gọn nhẹ"; 96 -> "Đẹp"; else -> "Cao nhất" } }) { vm.set(o.copy(jpeg = it)) }
                Toggle("Tự làm sáng ảnh tối", "Nâng vùng tối, giữ nguyên chỗ đã sáng như đèn, màn hình.", vm.look.auto > 0f) { vm.change(vm.look.copy(auto = if (it) 0.7f else 0f)) }
                Toggle("Khử nhiễu", null, vm.look.denoise > 0f) { vm.change(vm.look.copy(denoise = if (it) 0.45f else 0f)) }
            }
            Section("Lưu ảnh") {
                Toggle("Lưu cả ảnh gốc", "Giữ thêm tệp JPG chưa ghép. Ở kiểu RAW, tệp DNG luôn được lưu.", o.original) { vm.set(o.copy(original = it)) }
                Toggle("Mở ảnh ngay sau khi ghép", null, o.openAfter) { vm.set(o.copy(openAfter = it)) }
                Toggle("Đóng dấu tên lên ảnh", null, o.stamp) { vm.set(o.copy(stamp = it)) }
                if (o.stamp) {
                    OutlinedTextField(o.stampText, { vm.set(o.copy(stampText = it.take(40))) }, Modifier.fillMaxWidth(), label = { Text("Chữ trên ảnh") }, placeholder = { Text("AuraCam S24") }, singleLine = true)
                    Toggle("Kèm ngày chụp", null, o.stampDate) { vm.set(o.copy(stampDate = it)) }
                }
            }
            Section("Cảnh nền") {
                Text("Thêm ảnh, video hoặc gói .zip. Ứng dụng tự đo hướng sáng và màu của ảnh nền.", color = Mist, fontSize = 13.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton({ add.launch(arrayOf("image/*", "video/*", "application/zip", "application/octet-stream")) }) { Text("Thêm cảnh", color = Moon) }
                    OutlinedButton({ choose.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) { Text("Ghép ảnh có sẵn", color = Moon) }
                }
                vm.scenes.forEach { p ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(p.name, Modifier.weight(1f), color = Moon, fontSize = 15.sp)
                        TextButton({ exporting = p; save.launch("${p.id}.auracam.zip") }) { Text("Xuất", color = Aura) }
                        if (!p.builtin) TextButton({ deleting = p }) { Text("Xóa", color = Mist) }
                    }
                }
            }
            Section("Đặt lại") {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { OutlinedButton(vm::resetLook) { Text("Các thanh chỉnh", color = Moon) }; OutlinedButton({ resetting = true }) { Text("Mọi cài đặt", color = Moon) } }
            }
            Text("Nhận diện và ghép ảnh chạy hoàn toàn trên máy. Ứng dụng chỉ dùng mạng để xem và tải bản mới từ GitHub.", Modifier.padding(horizontal = 4.dp), color = Mist, fontSize = 13.sp)
        }
    }
    if (resetting) AlertDialog({ resetting = false }, { TextButton({ vm.resetAll(); resetting = false }) { Text("Đặt lại") } }, dismissButton = { TextButton({ resetting = false }) { Text("Hủy") } }, title = { Text("Đặt lại mọi cài đặt?") }, text = { Text("Mẫu chỉnh bạn đã lưu, cảnh đã thêm và ảnh đã chụp vẫn còn.") })
    deleting?.let { p ->
        AlertDialog({ deleting = null }, { TextButton({ vm.deletePack(p); deleting = null }) { Text("Xóa cảnh") } }, dismissButton = { TextButton({ deleting = null }) { Text("Giữ lại") } },
            title = { Text("Xóa “${p.name}”?") }, text = { Text("Ảnh đã chụp với cảnh này vẫn còn. Muốn dùng lại cảnh thì bạn phải thêm lại tệp.") })
    }
}

@Composable
private fun Section(title: String, content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) = Card { Text(title, color = Aura, fontSize = 15.sp, fontWeight = FontWeight.SemiBold); Column(Modifier.padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(14.dp), content = content) }

@Composable
private fun Toggle(title: String, note: String?, on: Boolean, onChange: (Boolean) -> Unit) = Row(Modifier.fillMaxWidth().toggleable(on, role = Role.Switch, onValueChange = onChange), verticalAlignment = Alignment.CenterVertically) {
    Column(Modifier.weight(1f)) { Text(title, color = Moon, fontSize = 16.sp); if (note != null) Text(note, color = Mist, fontSize = 13.sp) }
    Switch(on, null, Modifier.padding(start = 12.dp), colors = SwitchDefaults.colors(checkedThumbColor = Ink, checkedTrackColor = Aura))
}

@Composable
private fun <T> Choice(title: String, note: String?, all: List<T>, now: T, label: (T) -> String, onPick: (T) -> Unit) = Column(Modifier.fillMaxWidth()) {
    Text(title, color = Moon, fontSize = 16.sp); if (note != null) Text(note, color = Mist, fontSize = 13.sp)
    Row(Modifier.padding(top = 6.dp).horizontalScroll(rememberScrollState()).clip(RoundedCornerShape(50)).background(Ink).padding(2.dp)) { all.forEach { v -> Chip(label(v), v == now) { onPick(v) } } }
}

@Composable
private fun UpdateCard(vm: CameraViewModel) = Card {
    val u = vm.updater; Text("AuraCam S24 ${u.current}", color = Moon, fontSize = 16.sp)
    fun line(s: UpdateState) = when (s) {
        UpdateState.Unknown -> "Chưa kiểm tra bản mới."; UpdateState.Checking -> "Đang kiểm tra…"; UpdateState.UpToDate -> "Bạn đang dùng bản mới nhất."
        is UpdateState.Ready -> "Đã có bản ${s.version}. Ảnh và thiết lập được giữ nguyên."; is UpdateState.Downloading -> "Đang tải bản ${s.version}: ${(s.done * 100).roundToInt()}%"
        is UpdateState.Installing -> "Đang cài bản ${s.version}…"; is UpdateState.Failed -> s.why
    }
    val s = u.state; Text(line(s), color = Mist, fontSize = 13.sp)
    if (s is UpdateState.Downloading) LinearProgressIndicator({ s.done }, Modifier.fillMaxWidth().padding(top = 10.dp), color = Aura)
    val version = (s as? UpdateState.Ready)?.version ?: (s as? UpdateState.Failed)?.version
    if (version != null) Button({ u.install(version) }, Modifier.padding(top = 8.dp), colors = ButtonDefaults.buttonColors(Aura, Ink)) { Text("Cập nhật ngay") }
    else if (s is UpdateState.Unknown || s is UpdateState.UpToDate || s is UpdateState.Failed) OutlinedButton({ u.check(quiet = false) }, Modifier.padding(top = 8.dp)) { Text("Kiểm tra bản mới", color = Moon) }
}

@Composable
private fun Card(content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) = Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Panel).padding(16.dp), content = content)
