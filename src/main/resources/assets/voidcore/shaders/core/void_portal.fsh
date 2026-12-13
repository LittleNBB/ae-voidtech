#version 150

uniform sampler2D Sampler0;
uniform float GameTime;
uniform int Pass;
uniform float StepLength;
uniform vec2 Aperture;
in vec3 localPos;
flat in float frontView;
out vec4 fragColor;

float hash(vec2 p) {
    vec3 h = fract(p.xyx * vec3(0.1031, 0.1030, 0.0973));
    h += dot(h, h.yzx + 33.33);
    return fract((h.x + h.y) * h.z);
}

float noise(vec2 p) {
    vec2 i = floor(p);
    vec2 f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    return mix(mix(hash(i), hash(i + vec2(1, 0)), f.x),
               mix(hash(i + vec2(0, 1)), hash(i + vec2(1, 1)), f.x), f.y);
}

float clouds(vec2 p) {
    const mat2 turn = mat2(1.63, 1.21, -1.21, 1.63);
    return 0.57 * noise(p) + 0.29 * noise(turn * p + 7.1)
         + 0.14 * noise(turn * turn * p - 3.7);
}

void main() {
    vec2 p = localPos.xy;
    // Integer cycles per Minecraft day keep the motion continuous across the day boundary.
    float phase = 6.2831853 * fract(GameTime * 24.0);
    vec2 drift = vec2(cos(phase), sin(phase));
    float radius = mix(0.23, 0.59, smoothstep(-0.16, 0.34, p.y));
    vec2 q = abs(p) - Aperture + radius;
    float edge = length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - radius;
    edge += 0.041 * sin(6.0 * p.y + 2.0 * p.x + phase)
          + 0.023 * sin(9.0 * p.x - 3.0 * p.y - 2.0 * phase);

    if (Pass != 2) {
        if (edge > 0.0) discard;
        if (Pass == 1) {
            vec2 uv = clamp(0.5 + 0.5 * p / Aperture, 0.0, 1.0);
            fragColor = vec4(texture(Sampler0, uv).rgb, 1.0);
        } else {
            vec2 warp = vec2(noise(p * 1.7 + drift), noise(p * 1.9 - drift + 9.3));
            float depth = clouds(p * vec2(2.0, 1.6) + 1.9 * warp + drift);
            float folds = clouds(p * vec2(3.1, 4.8) - 2.4 * warp - drift);
            vec3 col = mix(vec3(0.038, 0.046, 0.085), vec3(0.29, 0.32, 0.43),
                           smoothstep(0.22, 0.81, depth));
            col += vec3(0.15, 0.18, 0.22) * smoothstep(0.52, 0.85, folds) * depth;
            fragColor = vec4(col, 1.0);
        }
        return;
    }

    float z = localPos.z;
    if (abs(edge) > 0.34 || abs(z) > 0.35) discard;
    vec2 ring = normalize(p / Aperture);
    // Advect the cloud field along the arch. Local depth displaces each filament independently.
    vec2 flow = mat2(drift.x, drift.y, -drift.y, drift.x) * ring;
    vec2 field = 2.8 * flow + vec2(edge * 4.0 + z * 2.2, z * 4.1 - edge * 2.7);
    float eddy = noise(field + 2.0 * drift);
    float billow = clouds(field + vec2(1.6, -1.4) * eddy);
    float rimWidth = mix(0.31, 0.25, frontView);
    vec2 crossSection = vec2((edge - 0.016 - 0.095 * (billow - 0.5)) / rimWidth,
                             (z - 0.075 * (eddy - 0.5)) / 0.34);
    float spread = length(crossSection);
    float core = 1.0 - smoothstep(0.0, 0.44, spread);
    float wisp = (1.0 - smoothstep(0.18, 1.0, spread)) * smoothstep(0.27, 0.76, billow);
    float density = 6.0 * core + 8.3 * wisp;
    float alpha = 1.0 - exp(-density * StepLength);
    if (alpha < 0.002) discard;
    vec3 smoke = mix(vec3(0.28, 0.36, 0.48), vec3(0.82, 0.88, 0.93),
                     clamp(0.47 * core + 0.82 * billow, 0.0, 1.0));
    fragColor = vec4(smoke, alpha);
}
