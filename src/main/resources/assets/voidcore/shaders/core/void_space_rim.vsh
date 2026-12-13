#version 150

#moj_import <fog.glsl>

in vec3 Position;
in ivec2 UV1;
in ivec2 UV2;

uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform vec3 EyeFraction;
uniform vec3 NoiseOrigin;
uniform int FogShape;

out vec3 edgePos;
out vec3 cloudPos;
out float vertexDistance;
flat out int edgeFlags;

void main() {
    edgePos = Position + EyeFraction - vec3(UV1, UV2.x);
    cloudPos = Position + EyeFraction + NoiseOrigin;
    edgeFlags = UV2.y;
    vertexDistance = fog_distance(Position, FogShape);
    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);
}
