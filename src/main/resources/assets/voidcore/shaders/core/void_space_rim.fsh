#version 150

#moj_import <fog.glsl>

uniform float GameTime;
uniform float Radius;
uniform float StepLength;
uniform float FogStart;
uniform float FogEnd;
uniform vec4 FogColor;

in vec3 edgePos;
in vec3 cloudPos;
in float vertexDistance;
flat in int edgeFlags;
out vec4 fragColor;

float hash(vec3 p) {
    // A periodic lattice keeps camera-origin changes and the animation loop continuous.
    p = mod(p, 16.0);
    p = fract(p * vec3(0.1031, 0.1030, 0.0973));
    p += dot(p, p.yxz + 33.33);
    return fract((p.x + p.y) * p.z);
}

float noise(vec3 p) {
    vec3 i = floor(p);
    vec3 f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    return mix(mix(mix(hash(i), hash(i + vec3(1, 0, 0)), f.x),
                   mix(hash(i + vec3(0, 1, 0)), hash(i + vec3(1, 1, 0)), f.x), f.y),
               mix(mix(hash(i + vec3(0, 0, 1)), hash(i + vec3(1, 0, 1)), f.x),
                   mix(hash(i + vec3(0, 1, 1)), hash(i + vec3(1, 1, 1)), f.x), f.y), f.z);
}

float clouds(vec3 p) {
    return 0.57 * noise(p) + 0.29 * noise(2.0 * p + 7.1) + 0.14 * noise(4.0 * p - 3.7);
}

float segmentDistance(vec3 p, int axis, float sign) {
    vec3 nearest = vec3(0.0);
    nearest[axis] = sign * clamp(sign * p[axis], 0.0, 1.0);
    return length(p - nearest);
}

bool ownsJunction(vec3 p, int connections, int ownDirection, float distance, out vec3 weights) {
    weights = vec3(0.0);
    for (int direction = 0; direction < 6; direction++) {
        if (direction == ownDirection || (connections & (1 << direction)) == 0) continue;
        float other = segmentDistance(p, direction / 2, direction % 2 == 0 ? -1.0 : 1.0);
        if (other < distance || (other == distance && direction < ownDirection)) {
            return false;
        }
        weights[direction / 2] += max(0.0, 1.0 - other / Radius);
    }
    return true;
}

vec2 flowingClouds(vec3 weights, float phase) {
    vec2 density = vec2(0.0);
    for (int axis = 0; axis < 3; axis++) {
        if (weights[axis] <= 0.0) continue;
        vec3 field = 6.0 * cloudPos;
        // Keep each current broad along the edge so its surface remains connected as it flows.
        field[axis] = 0.9 * cloudPos[axis] - 16.0 * phase;
        float billow = clouds(field);
        float fold = clouds(field + 1.7 * billow + vec3(3.1, -2.7, 5.3));
        density += weights[axis] * vec2(billow, fold);
    }
    return density / (weights.x + weights.y + weights.z);
}

void main() {
    int axis = edgeFlags & 3;
    float distance = segmentDistance(edgePos, axis, 1.0);
    if (distance > Radius) discard;
    vec3 fromEnd = edgePos;
    fromEnd[axis] -= 1.0;
    vec3 startWeights;
    vec3 endWeights;
    if (!ownsJunction(edgePos, (edgeFlags >> 2) & 63, 2 * axis + 1, distance, startWeights)
        || !ownsJunction(fromEnd, (edgeFlags >> 8) & 63, 2 * axis, distance, endWeights)) discard;

    float phase = fract(GameTime * 24.0);
    vec3 weights = startWeights + endWeights;
    weights[axis] += max(0.00001, 1.0 - distance / Radius);
    // Incident edges share the same blend, so the moving current turns smoothly around corners.
    vec2 cloud = flowingClouds(weights, phase);
    float billow = cloud.x;
    float fold = cloud.y;
    float width = 0.090 + 0.018 * (billow - 0.5);
    float spread = distance / width;
    float body = 1.0 - smoothstep(0.88, 1.13, spread);
    float surface = exp(-pow((spread - 0.76) / 0.13, 2.0));
    float current = smoothstep(0.49, 0.79, fold);
    float density = 2.7 * body + 1.6 * surface * current;
    float alpha = 1.0 - exp(-density * StepLength);
    if (alpha < 0.001) discard;
    vec3 fluid = mix(vec3(0.035, 0.040, 0.048), vec3(0.105, 0.118, 0.132),
                     clamp(0.42 * billow + 0.32 * fold, 0.0, 1.0));
    fluid = mix(fluid, vec3(0.34, 0.37, 0.40), surface * current * 0.82);
    fragColor = linear_fog(vec4(fluid, alpha), vertexDistance, FogStart, FogEnd, FogColor);
}
