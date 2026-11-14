#version 150

in vec3 Position;
in vec3 Normal;

uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform mat4 BodyMat;
uniform mat3 NormalMat;

out vec3 scenePos;
out vec3 sceneNormal;

void main() {
    vec4 world = BodyMat * vec4(Position, 1.0);
    scenePos = world.xyz;
    sceneNormal = NormalMat * Normal;
    gl_Position = ProjMat * ModelViewMat * world;
}
