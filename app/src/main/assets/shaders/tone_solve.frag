#version 300 es
#include common.glsl
// Bước 2: bộ lọc tự dẫn hướng, giữ ranh giới lớn nên kéo sáng vùng tối không sinh quầng.
uniform sampler2D uTex; in vec2 vUv; out vec4 o;
void main() { vec2 m = texture(uTex, vUv).rg; float v = max(m.y - m.x * m.x, 0.0), a = v / (v + 0.0045); o = vec4(a, m.x * (1.0 - a), 0.0, 1.0); }
