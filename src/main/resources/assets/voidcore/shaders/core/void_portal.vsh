#version 150

in vec3 Position;
uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
out vec3 localPos;
flat out float frontView;

void main() {
    localPos = Position;
    // Local +Z points inward. Use the camera-to-center direction so turning in place keeps the rim stable.
    vec3 toCenter = ModelViewMat[3].xyz;
    float facing = dot(toCenter, ModelViewMat[2].xyz) / max(length(toCenter), 0.0001);
    frontView = smoothstep(0.15, 0.85, facing);
    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);
}
