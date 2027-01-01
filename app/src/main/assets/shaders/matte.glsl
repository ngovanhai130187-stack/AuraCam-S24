// alpha ở độ phân giải đầy đủ. hair = 1 giữ bán trong suốt cho tóc, 0 cho viền áo gọn hơn.
// uTrust: bộ lọc được lệch khỏi mặt nạ bao xa; mặt nạ càng nét thì càng ít.
uniform float uTrust;
float matte(vec2 uv, vec3 I, float hair) {
    vec4 ab = texture(uAb, uv); vec2 m = texture(uMask, uv).rg;
    float a = clamp(dot(ab.rgb, I - 0.5) + ab.a + 0.5, 0.0, 1.0), t = mix(uTrust, 0.85, hair);
    a = clamp(a, m.r - t, m.r + t * mix(0.8, 0.6, hair));
    a = mix(a, 1.0, smoothstep(0.82, 0.97, m.g));
    a *= smoothstep(mix(0.05, 0.01, hair), mix(0.22, 0.12, hair), m.g);
    return mix(smoothstep(0.15, 0.85, a), smoothstep(0.06, 0.94, a), hair);
}
