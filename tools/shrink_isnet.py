"""Nén trọng số IS-Net về int8 (theo từng kênh) để APK nhỏ đi bốn lần; lúc nạp, ONNX Runtime bung lại thành float.
   python shrink_isnet.py isnet-general-use.onnx app/src/main/assets/models/isnet.onnx
   Tệp gốc: https://github.com/danielgatis/rembg/releases/download/v0.0.0/isnet-general-use.onnx (Apache 2.0, xuebinqin/DIS)"""
import sys, numpy as np, onnx
from onnx import helper as H, numpy_helper as N
m = onnx.load(sys.argv[1]); g = m.graph
del g.output[1:]  # chỉ cần bản đồ chính
for o in m.opset_import:
    if o.domain in ('', 'ai.onnx'): print('opset', o.version); o.version = max(o.version, 13) if o.version >= 13 else o.version
# Bỏ các nhánh không dẫn tới đầu ra.
make = {o: n for n in g.node for o in n.output}; need, todo = set(), [g.output[0].name]
while todo:
    n = make.get(todo.pop())
    if n is not None and id(n) not in need: need.add(id(n)); todo += list(n.input)
keep = [n for n in g.node if id(n) in need]; used = {i for n in keep for i in n.input}
init, new, extra = [], [], []
for t in g.initializer:
    if t.name not in used: continue
    a = N.to_array(t)
    if a.dtype == np.float32 and a.ndim == 4 and a.size > 2000:
        s = np.maximum(np.abs(a).reshape(a.shape[0], -1).max(1), 1e-9) / 127
        q = np.clip(np.round(a / s[:, None, None, None]), -127, 127).astype(np.int8)
        init += [N.from_array(q, t.name + '.q'), N.from_array(s.reshape(-1, 1, 1, 1).astype(np.float32), t.name + '.s')]
        new += [H.make_node('Cast', [t.name + '.q'], [t.name + '.f'], to=1), H.make_node('Mul', [t.name + '.f', t.name + '.s'], [t.name])]
    else: init.append(t)
del g.initializer[:]; g.initializer.extend(init); del g.node[:]; g.node.extend(new + keep); del g.value_info[:]
ins = [i for i in g.input if i.name in used and i.name not in {t.name for t in g.initializer}]; names = {x.name.rsplit('.', 1)[0] for x in init}
ins = [i for i in ins if i.name not in names]; del g.input[:]; g.input.extend(ins)
onnx.checker.check_model(m); onnx.save(m, sys.argv[2])
