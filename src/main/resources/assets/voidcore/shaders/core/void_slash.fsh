#version 150

uniform float Clock;
in vec2 local;
in vec4 effect;
out vec4 fragColor;

float hash(vec2 cell) {
    vec3 seed = fract(cell.xyx * vec3(.1031, .1030, .0973));
    seed += dot(seed, seed.yzx + 33.33);
    return fract((seed.x + seed.y) * seed.z);
}

float grain(vec2 point) {
    vec2 cell = floor(point);
    vec2 part = fract(point);
    part = part * part * (3.0 - 2.0 * part);
    return mix(mix(hash(cell), hash(cell + vec2(1, 0)), part.x),
               mix(hash(cell + vec2(0, 1)), hash(cell + vec2(1, 1)), part.x), part.y);
}

float cloud(vec2 point) {
    mat2 turn = mat2(1.65, 1.31, -1.31, 1.65);
    float density = .56 * grain(point);
    point = turn * point;
    density += .27 * grain(point);
    point = turn * point;
    return density + .13 * grain(point) + .06 * grain(turn * point);
}

float motes(vec2 point) {
    vec2 cell = floor(point);
    float seed = hash(cell);
    vec2 offset = fract(point) - vec2(.25 + .5 * seed, .25 + .5 * hash(cell + 4.3));
    float radius = length(offset * vec2(1.0, .42));
    return (1.0 - smoothstep(.022, .095, radius)) * smoothstep(.73, .95, seed);
}

vec4 wake(float taper) {
    float age = local.y;
    vec2 point = vec2(local.x * 14.0 + 20.0 * effect.g, age * 2.6 - Clock * 5.0);
    float mist = cloud(point + .8 * grain(point * .52));
    float streak = grain(point * vec2(4.2, .65) + mist);
    float fleck = motes(point * vec2(2.8, 3.4));
    float opacity = smoothstep(.27, .84, mist + streak * .23) * .52 + fleck;
    opacity *= (1.0 - smoothstep(.0, 1.0, age)) * smoothstep(.0, .72, taper);
    return vec4(mix(vec3(.29, .38, .47), vec3(.94, .98, 1), mist + fleck), opacity);
}

void main() {
    float taper = max(0.0, 1.0 - abs(local.x));
    if (effect.r > .5) {
        fragColor = wake(taper);
        return;
    }
    float width = taper * (1.42 - .42 * taper);
    float side = sign(local.y);
    vec2 drift = vec2(local.x * 8.0 - Clock * 1.7, local.y * 2.4 + Clock * .68);
    float veil = cloud(drift);
    float tear = cloud(vec2(local.x * 23.0, side * 11.0 + Clock * .58));
    float radius = abs(local.y + (veil - .5) * .052 * width);
    float lip = width * (.235 + .115 * (tear - .5)) * effect.a;
    float distanceToLip = radius - lip;
    float feather = max(.002, fwidth(local.y) * .72);
    float rim = width * (.042 + .099 * tear);
    float inner = 1.0 - smoothstep(-feather, feather, distanceToLip);
    float solid = 1.0 - smoothstep(rim - feather, rim + feather, distanceToLip);
    vec2 current = vec2(local.x * 13.0 - Clock * 3.0, local.y * 6.4 + Clock * .8);
    float density = cloud(current + 2.6 * veil);
    float light = smoothstep(.16, .72, density * .72 + veil * .52 - radius * .55);
    vec3 voidColor = mix(vec3(.30, .38, .46), vec3(.995, 1, 1), light);
    voidColor += .14 * (1.0 - smoothstep(.0, .078, radius));
    vec3 color = mix(vec3(.014, .025, .052) + .105 * tear * tear, voidColor, inner);
    float outer = max(0.0, distanceToLip - rim);
    float haze = (1.0 - smoothstep(.0, .52, outer)) * smoothstep(.2, .9, veil) * .55;
    float thread = abs(outer - (.055 + .16 * (veil - .38)) * width);
    float filaments = (1.0 - smoothstep(.002, .012 + feather, thread)) * smoothstep(.43, .72, tear);
    float sparks = motes(vec2(local.x * 39.0 - Clock * .6, radius * 9.0 - Clock * 3.2 + 9.0 * side));
    float mist = (haze + filaments + sparks) * smoothstep(.0, .48, taper) * (1.0 - smoothstep(.78, 1.0, radius));
    color = mix(vec3(.63, .73, .83) + sparks * .4, color, solid);
    fragColor = vec4(color, max(solid, mist) * effect.a);
}
