#version 300 es
#include common.glsl
// Lớp sáng tối lớn của ảnh, bước 1: độ sáng cảm nhận và bình phương của nó.
uniform sampler2D uSrc; in vec2 vUv; out vec4 o;
void main() { float y = sqrt(luma(toLinear(texture(uSrc, vUv).rgb))); o = vec4(y, y * y, 0.0, 1.0); }
