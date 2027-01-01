#version 300 es
#include common.glsl
// Hoàn thiện cả khung: sáng, tương phản, màu, độ trong, nét, tối góc, hạt phim.
uniform sampler2D uTex, uSoft; uniform vec2 uPx, uOut; uniform float uSeed;
uniform vec4 uLight;  // sáng, tương phản, vùng tối, vùng sáng
uniform vec4 uColor;  // ấm, rực, tối góc, hạt
uniform vec2 uCrisp;  // độ trong, nét
in vec2 vUv; out vec4 o;
float grainAt(vec2 px) { vec2 q = px * (3000.0 / uOut.x) / 1.6; return vnoise(q + uSeed) + vnoise(q * 1.9 + uSeed + 31.0) - 1.0; }
void main() {
    vec3 c = texture(uTex, vUv).rgb; float y = luma(c);
    if (uCrisp.y > 0.0) { // nét: hai bán kính, chặn biên độ nên mép không bị viền
        float n = luma(texture(uTex, vUv + vec2(uPx.x, 0)).rgb) + luma(texture(uTex, vUv - vec2(uPx.x, 0)).rgb) + luma(texture(uTex, vUv + vec2(0, uPx.y)).rgb) + luma(texture(uTex, vUv - vec2(0, uPx.y)).rgb);
        vec2 d = uPx * 1.8; float f = luma(texture(uTex, vUv + d).rgb) + luma(texture(uTex, vUv - d).rgb) + luma(texture(uTex, vUv + vec2(d.x, -d.y)).rgb) + luma(texture(uTex, vUv + vec2(-d.x, d.y)).rgb);
        float e = (y - n * 0.25) * 1.2 + (y - f * 0.25) * 0.7; e = sign(e) * max(abs(e) - 0.006, 0.0); c += clamp(e * uCrisp.y * 1.7, -0.09, 0.09);
    }
    float soft = luma(texture(uSoft, vUv).rgb), mid = 1.0 - pow(abs(2.0 * y - 1.0), 2.0);
    c += clamp(y - soft, -0.16, 0.16) * uCrisp.x * 0.75 * mid;
    c = clamp(c, 0.0, 1.0);
    c = pow(c, vec3(exp2(-uLight.x * 0.85)));
    y = luma(c); c += uLight.z * 0.34 * y * pow(1.0 - y, 3.0) * 2.4 * (c + 0.05) / (y + 0.05); c += uLight.w * 0.30 * y * y * (1.0 - y * 0.6);
    c = clamp(c, 0.0, 1.0); vec3 s = c * c * (3.0 - 2.0 * c); c = mix(c, uLight.y > 0.0 ? s : 0.5 + (c - 0.5) * 0.62 + 0.02, abs(uLight.y) * 0.85);
    c *= 1.0 + uColor.x * vec3(0.13, 0.015, -0.15);
    y = luma(c); float sat = max(c.r, max(c.g, c.b)) - min(c.r, min(c.g, c.b)); // màu đã rực thì tăng ít, da không bị cháy cam
    c = mix(vec3(y), c, 1.0 + uColor.y * (uColor.y > 0.0 ? 0.85 * (1.0 - 0.75 * sat) : 1.0));
    vec2 q = (vUv - 0.5) * vec2(0.9, 1.0); c *= 1.0 - uColor.z * smoothstep(0.08, 0.50, dot(q, q)) * 0.85;
    c += grainAt(gl_FragCoord.xy) * uColor.w * (1.15 - 0.7 * luma(c)) + (hash12(gl_FragCoord.xy) - 0.5) / 255.0;
    o = vec4(clamp(c, 0.0, 1.0), 1.0);
}
