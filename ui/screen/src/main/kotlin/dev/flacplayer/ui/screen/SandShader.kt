package dev.flacplayer.ui.screen

/** What every visualizer is given, and the noise they share. */
internal const val SHADER_HEAD = """
uniform float2 size;
uniform float phase;
uniform float energy;
uniform float2 jitter;
uniform shader mask;
layout(color) uniform half4 ground;
layout(color) uniform half4 first;
layout(color) uniform half4 second;
layout(color) uniform half4 third;

float hash(float2 p) {
    float3 q = fract(float3(p.xyx) * 0.1031);
    q += dot(q, q.yzx + 33.33);
    return fract((q.x + q.y) * q.z);
}

float noise(float2 p) {
    float2 i = floor(p);
    float2 f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    return mix(mix(hash(i), hash(i + float2(1.0, 0.0)), f.x),
               mix(hash(i + float2(0.0, 1.0)), hash(i + float2(1.0, 1.0)), f.x), f.y);
}

float fbm(float2 p) {
    return 0.57 * noise(p) + 0.29 * noise(p * 2.13) + 0.14 * noise(p * 4.41);
}

"""

/**
 * The face as sand: the cover's patches, pushed about by drifting noise and ringed with ripples, under
 * film grain. All of it is worked out on the graphics chip.
 */
internal const val SAND_SHADER = SHADER_HEAD + """
half3 layer(half3 under, half3 color, float m, float wobble) {
    // The patch itself, then ridges running down its slope like wind marks around a stone.
    under = mix(under, color, half(smoothstep(0.38, 0.62, m + wobble) * 0.82));
    float slope = smoothstep(0.02, 0.2, m) * (1.0 - smoothstep(0.75, 0.98, m));
    float ridge = sin((m + wobble * 0.6) * 46.0 - phase * 3.0);
    return under + (color * 0.55 + 0.25) * half(slope * smoothstep(0.55, 1.0, ridge) * 0.5)
        - half(slope * smoothstep(0.55, 1.0, -ridge) * 0.14);
}

half4 main(float2 at) {
    float2 p = at / size.x;
    float2 flow = float2(fbm(p * 2.3 + float2(phase * 0.11, 0.0)),
                         fbm(p * 2.3 + float2(5.2, 1.3 - phase * 0.09))) - 0.5;
    float fine = fbm(p * 11.0 + flow * 4.0 + phase * 0.05);
    // The cover keeps its proportions, and repeats mirrored so there are patches all over the face.
    float2 uv = (at - 0.5 * size) / (size.x * 0.8) + 0.5 + flow * (0.34 + 0.3 * energy) + (fine - 0.5) * 0.07;
    uv += 0.06 * float2(sin(phase * 0.21), cos(phase * 0.17));
    half4 m = mask.eval(uv * ${MASK_SIDE}.0);
    float wobble = (fine - 0.5) * (0.22 + 0.2 * energy);

    half3 color = ground.rgb;
    // Long ripples across the open sand.
    float dune = sin((p.y + flow.x * 0.5 + flow.y * 0.3) * 70.0 - phase * 2.0);
    color += half(dune * 0.035 + (fine - 0.5) * 0.16);
    color = layer(color, first.rgb, m.r, wobble);
    color = layer(color, second.rgb, m.g, -wobble);
    color = layer(color, third.rgb, m.b, wobble * 0.7);

    // Grains of sand that stay put, then film grain that does not.
    float2 cell = floor(at);
    float grain = hash(cell);
    color += half(step(0.975, grain) * 0.22 - step(grain, 0.04) * 0.14);
    color += half((hash(cell + jitter) - 0.5) * 0.17);
    float2 v = at / size - 0.5;
    color *= half(1.0 - 0.55 * dot(v, v));
    return half4(color, 1.0);
}
"""
