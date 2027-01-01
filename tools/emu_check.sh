#!/usr/bin/env bash
# Chạy trên máy ảo đã bật: bài thử đường ghép ảnh, rồi mở app thật và chụp màn hình.
mkdir -p emu
# Bấm vào nút theo chữ hoặc mô tả của nó.
tap() {
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null; adb pull /sdcard/ui.xml emu/ui.xml >/dev/null
  xy=$(python3 - "$1" <<'P'
import re,sys
import xml.etree.ElementTree as E
for n in E.parse('emu/ui.xml').iter('node'):
    if sys.argv[1] in (n.get('text'), n.get('content-desc')):
        x,y,z,w = map(int, re.findall(r'\d+', n.get('bounds'))); print((x+z)//2, (y+w)//2); break
P
)
  [ -n "$xy" ] && adb shell input tap $xy || echo "Không thấy nút $1"
}
./gradlew :app:connectedDebugAndroidTest -PemulatorAbi; test_rc=$?; echo "::notice title=Bài thử thiết bị::mã thoát $test_rc"
# Mở đúng bản phát hành (đã qua R8): có lỗi chỉ xuất hiện ở bản này.
./gradlew --stop
adb uninstall vn.auracam.s24 >/dev/null 2>&1
adb install -r /tmp/thu.apk || exit 1
adb shell pm grant vn.auracam.s24 android.permission.CAMERA
# Đúng kích thước màn hình mặc định của S24 Ultra (384 × 832 dp).
adb shell wm size 1080x2340; adb shell wm density 450
adb logcat -c
adb shell am start -W -n vn.auracam.s24/.MainActivity
sleep 25
adb exec-out screencap -p > emu/app.png
for t in "Cảnh" "Mẫu" "Màu" "Làm đẹp" "Ánh sáng"; do tap "$t"; sleep 15; adb exec-out screencap -p > "emu/tab_$t.png"; done
tap "Cài đặt"; sleep 12; adb exec-out screencap -p > emu/caidat.png; adb shell input keyevent BACK; sleep 10
tap "Chụp"
# Chờ ảnh đã ghép (tên không có _goc); GPU mềm của máy ảo chậm hơn điện thoại rất nhiều.
for i in $(seq 40); do sleep 6; done_photo=$(adb shell ls /sdcard/DCIM/AuraCam 2>/dev/null | tr -d '\r' | grep '^AURA.*jpg$' | grep -v _goc | head -1); [ -n "$done_photo" ] && break; done
echo "Ảnh ghép: ${done_photo:-chưa có} sau $((i * 6)) giây"; adb exec-out screencap -p > emu/chup.png
adb shell input keyevent KEYCODE_WAKEUP; sleep 20; tap "Xem ảnh vừa chụp"; sleep 12; adb exec-out screencap -p > emu/xem.png
photos=$(adb shell ls /sdcard/DCIM/AuraCam | tr -d '\r' | tr '\n' ' '); adb pull /sdcard/DCIM/AuraCam emu/anh
adb logcat -d > emu/logcat.txt
# Tóm tắt hiện ngay ở trang của lượt chạy.
echo "::notice title=Ảnh đã lưu::$photos"
echo "::notice title=Nhật ký app::$(grep -E 'MatteNet|PhotoProcessor|CameraViewModel|AuraCam' emu/logcat.txt | cut -c32-230 | tail -15 | tr '\n' '|')"
# In ảnh thu nhỏ vào nhật ký để xem được mà không cần tải artifact.
python3 -m pip install -q --break-system-packages pillow && python3 - <<'P'
import base64, glob, io
from PIL import Image
for f in sorted(glob.glob('emu/*.png') + glob.glob('emu/anh/**/*.jpg', recursive=True)):
    try:
        im = Image.open(f).convert('RGB'); im.thumbnail((480, 900)); b = io.BytesIO(); im.save(b, 'JPEG', quality=70)
        t = base64.b64encode(b.getvalue()).decode(); print('ANH-BD', f.replace(' ', '_')); [print('ANH', t[i:i + 2000]) for i in range(0, len(t), 2000)]
    except Exception as e: print('không đọc được', f, e)
P
[ -n "$done_photo" ] || { echo "::error::Bấm chụp mà không có ảnh ghép nào được lưu"; grep -E 'AndroidRuntime|PhotoProcessor|CameraViewModel|MatteNet' emu/logcat.txt | tail -40; exit 1; }
adb shell pidof vn.auracam.s24 || { echo "App không còn chạy"; grep -A30 "FATAL EXCEPTION" emu/logcat.txt; exit 1; }
exit $test_rc
