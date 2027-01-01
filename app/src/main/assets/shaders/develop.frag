#version 300 es
#include common.glsl
// "Tráng ảnh": khử nhiễu, làm sáng vùng tối, giữ nguyên vùng đã sáng (đèn, cửa sổ, màn hình).
uniform sampler2D uSrc, uBase; uniform vec2 uPx; uniform vec4 uTone; // ev, kéo vùng tối, khử nhiễu, mức nhiễu
in vec2 vUv; out vec4 o;
const vec2 TAPS[12] = vec2[12](vec2(-0.33, -0.94), vec2(0.64, -0.76), vec2(0.98, 0.19), vec2(0.45, 0.89), vec2(-0.48, 0.87), vec2(-0.99, 0.05), vec2(-0.45, -0.28), vec2(0.17, -0.50), vec2(0.53, 0.02), vec2(0.06, 0.52), vec2(-0.47, 0.25), vec2(-0.80, -0.55));
void main() {
    vec3 c = texture(uSrc, vUv).rgb; vec2 ab = texture(uBase, vUv).rg; float y0 = sqrt(luma(toLinear(c)));
    if (uTone.z > 0.0) {
        float dark = 1.0 - smoothstep(0.15, 0.65, y0), sig = uTone.w * (0.6 + 1.6 * dark) + 0.005; vec3 s = c; float t = 1.0;
        for (int i = 0; i < 12; i++) { vec3 k = texture(uSrc, vUv + TAPS[i] * uPx * 2.6).rgb, d = k - c; float w = exp(-dot(d, d) / (6.0 * sig * sig)); s += k * w; t += w; }
        s /= t; vec3 wide = textureLod(uSrc, vUv, 3.0).rgb; // nhiễu màu nằm ở dải rộng hơn nhiễu sáng
        float ys = luma(s); vec3 cs = s - ys, cw = wide - luma(wide); cs = mix(cs, cw, 0.7 * exp(-dot(cs - cw, cs - cw) / (60.0 * sig * sig)));
        c = mix(c, vec3(ys) + cs, uTone.z * (0.55 + 0.45 * dark));
    }
    vec3 L = toLinear(clamp(c, 0.0, 1.0)); float b = clamp(ab.x * y0 + ab.y, 0.001, 1.0);
    // Mỗi vùng được nâng theo độ sáng của chính nó; chỗ tối hẳn chỉ nâng vừa để đen vẫn là đen.
    float room = 1.0 - smoothstep(0.45, 0.92, b), ev = uTone.x > 0.0 ? uTone.x * room : uTone.x * smoothstep(0.3, 0.8, b);
    ev += uTone.y * 1.3 * smoothstep(0.02, 0.14, b) * (1.0 - smoothstep(0.16, 0.50, b));
    L *= exp2(ev); float m = max(L.r, max(L.g, L.b)); if (m > 0.85) L *= (0.85 + 0.15 * (1.0 - exp(-(m - 0.85) / 0.15))) / m;
    float l = luma(L); L = mix(vec3(l), L, 1.0 + 0.10 * clamp(ev, 0.0, 1.5)); // vùng vừa nâng sáng thường nhạt màu
    o = vec4(clamp(toSrgb(L) + (hash12(gl_FragCoord.xy) - 0.5) / 255.0, 0.0, 1.0), 1.0);
}
