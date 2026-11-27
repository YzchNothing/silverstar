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
out vec3 mPos;

void main() {
    vec4 cam = ModelViewMat * vec4(Position, 1.0);
    // fPos 是「这个像素在相机坐标系里的位置」——用来做跟着镜头走的效果。
    fPos = cam.xyz;
    // mPos 是「这个像素在物品自己的坐标系里」。物品坐标是 0~1 的方块空间，
    // 剑身沿着 (x+y) 那条对角线躺——所以沿剑方向的长度看 x+y，横向距离看 x-y。
    mPos = Position;
    texCoord0 = UV0;
    vertexColor = Color;
    gl_Position = ProjMat * cam;
}
