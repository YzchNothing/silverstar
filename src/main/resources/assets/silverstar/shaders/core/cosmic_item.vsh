#version 150

in vec3 Position;
in vec4 Color;
in vec2 UV0;
in ivec2 UV2;
in vec3 Normal;

uniform mat4 ModelViewMat;
uniform mat4 ProjMat;

out vec4 vertexColor;
out vec2 texCoord0;
out vec3 fPos;

void main() {
    vec4 cam = ModelViewMat * vec4(Position, 1.0);
    // fPos 是「这个像素在相机坐标系里的位置」——星云按它算，所以剑一动，星云跟着走，
    // 但不会像贴图那样被剑身拉伸。
    fPos = cam.xyz;
    texCoord0 = UV0;
    vertexColor = Color;
    gl_Position = ProjMat * cam;
}
