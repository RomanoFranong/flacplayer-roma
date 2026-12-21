package dev.flacplayer.ui.screen

/** Which drawing a reactive theme puts on the face. */
enum class Visual(internal val shader: String) {
    Sand(SAND_SHADER),
    Aurora(AURORA_SHADER),
    Grooves(GROOVES_SHADER),
    Halftone(HALFTONE_SHADER),
}

/** Curtains of light in the cover's colours, hanging in a night sky. They drift at their own pace; each kick drum lights them up. */
private const val AURORA_SHADER = SHADER_HEAD + """
half3 curtain(float2 p, float y, float i, half3 color) {
    float x = p.x + 0.16 * sin(p.y * 2.6 + phase * 0.5 + i * 2.1)
        + 0.3 * (fbm(float2(p.y * 1.5 + i * 7.0, phase * 0.16)) - 0.5);
    // The cover decides where along the sky this colour is strongest.
    half4 m = mask.eval(float2(x * 0.7 + i * 0.31, 0.2 + 0.3 * i) * ${MASK_SIDE}.0);
    float here = i < 0.5 ? m.r : (i < 1.5 ? m.g : m.b);
    float band = smoothstep(0.34, 0.72, fbm(float2(x * 3.6 + i * 3.0, phase * 0.2)) + here * 0.22);
    float rays = noise(float2(x * 34.0 + i * 11.0, phase * 0.7));
    // A sharp lower edge and a long fade upwards.
    float hang = 0.42 + 0.24 * i + 0.22 * (fbm(float2(x * 3.0, i * 5.0 + phase * 0.12)) - 0.5);
    float up = hang - y;
    float fall = up > 0.0 ? exp(-up * 3.8) : exp(up * 30.0);
    return color * half(fall * band * (0.45 + 0.75 * rays) * (0.4 + 1.6 * energy));
}

half4 main(float2 at) {
    float2 p = at / size.x;
    float y = at.y / size.y;
    half3 color = ground.rgb * 0.18 + half3(0.0, 0.01, 0.03) * half(1.0 - y);
    color += curtain(p, y, 0.0, first.rgb);
    color += curtain(p, y, 1.0, second.rgb);
    color += curtain(p, y, 2.0, third.rgb);
    float2 cell = floor(at);
    color += half(step(0.9975, hash(cell)) * (0.25 + 0.25 * sin(phase * 2.0 + hash(cell.yx) * 40.0)));
    color += half((hash(cell + jitter) - 0.5) * 0.08);
    return half4(color, 1.0);
}
"""

/** A record's surface around the wheel, tinted by the cover; the grooves buckle and ripple with the music. */
private const val GROOVES_SHADER = SHADER_HEAD + """
half4 main(float2 at) {
    float2 d = (at - size * float2(0.5, 0.67)) / size.x;
    float r = length(d);
    float a = atan(d.y, d.x);
    float2 around = float2(cos(a), sin(a));
    float warp = fbm(around * 2.2 + float2(r * 3.0 - phase * 0.25, phase * 0.08)) - 0.5;
    float rr = r + warp * (0.05 + 0.16 * energy);
    float turn = phase * 0.12;
    float2 turned = float2(d.x * cos(turn) - d.y * sin(turn), d.x * sin(turn) + d.y * cos(turn));
    half4 m = mask.eval((turned * 0.75 + 0.5 + warp * 0.25) * ${MASK_SIDE}.0);

    half3 color = mix(ground.rgb, first.rgb, half(0.25 + 0.3 * (warp + 0.5))) * 0.72;
    color = mix(color, first.rgb * 0.9, half(smoothstep(0.3, 0.7, m.r)));
    color = mix(color, second.rgb * 0.9, half(smoothstep(0.3, 0.7, m.g)));
    color = mix(color, third.rgb * 0.9, half(smoothstep(0.3, 0.7, m.b)));
    float groove = sin(rr * 210.0);
    color *= half(0.76 + 0.24 * groove);
    // Rings travelling outwards.
    float ring = smoothstep(0.82, 1.0, sin(rr * 24.0 - phase * 5.0));
    color += (second.rgb * 0.6 + 0.3) * half(ring * (0.3 + 0.5 * energy));
    // Light lying across the grooves.
    float sheen = pow(abs(cos(a + 0.8 + warp * 0.6)), 22.0);
    color += half(sheen * (0.13 + 0.07 * groove));
    float2 cell = floor(at);
    color += half((hash(cell + jitter) - 0.5) * 0.1);
    float2 v = at / size - 0.5;
    color *= half(1.0 - 0.4 * dot(v, v));
    return half4(color, 1.0);
}
"""

/** A printed dot screen: the cover's patches as dots that swell as waves pass through. */
private const val HALFTONE_SHADER = SHADER_HEAD + """
half4 main(float2 at) {
    float pitch = size.x / 30.0;
    // The grid sits at an angle, as printers' screens do.
    const float c = 0.966;
    const float s = 0.259;
    float2 q = float2(c * at.x - s * at.y, s * at.x + c * at.y);
    float2 middle = (floor(q / pitch) + 0.5) * pitch;
    float2 back = float2(c * middle.x + s * middle.y, -s * middle.x + c * middle.y);
    float2 p = back / size.x;
    float2 flow = float2(fbm(p * 2.0 + float2(phase * 0.1, 0.0)), fbm(p * 2.0 + float2(3.1, -phase * 0.08))) - 0.5;
    float2 uv = (back - 0.5 * size) / (size.x * 0.8) + 0.5 + flow * (0.4 + 0.4 * energy);
    half4 m = mask.eval(uv * ${MASK_SIDE}.0);

    half3 ink = ground.rgb * 1.5;
    float cover = 0.0;
    if (m.r > cover) { cover = m.r; ink = first.rgb; }
    if (m.g > cover) { cover = m.g; ink = second.rgb; }
    if (m.b > cover) { cover = m.b; ink = third.rgb; }
    float wave = sin(length(p - float2(0.5, 1.35)) * 13.0 - phase * 3.5);
    float fill = clamp(0.3 + 0.55 * smoothstep(0.2, 0.7, cover) + 0.22 * wave + 0.5 * energy * (flow.x + 0.3),
                       0.1, 1.1);
    float radius = pitch * 0.56 * fill;
    float dot_ = 1.0 - smoothstep(radius - 0.8, radius + 0.8, distance(q, middle));

    half3 color = mix(ground.rgb * 0.3, ink, half(dot_));
    float2 cell = floor(at);
    color += half((hash(cell + jitter) - 0.5) * 0.11);
    float2 v = at / size - 0.5;
    color *= half(1.0 - 0.45 * dot(v, v));
    return half4(color, 1.0);
}
"""
