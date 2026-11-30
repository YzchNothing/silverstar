#version 150

// 彩虹史莱姆方块那套着色器的顶点阶段（照搬 arcanevortex 的 rainbow_slime_block.vsh，
// 只把输出改成我们这条管线认的几个名字：vertexDistance / vertexColor / texCoord0）。
//
// 它不参与形变，也不做世界方向采样——那个着色器整个颜色都在屏幕空间里算，
// 顶点只负责摆位置、递上贴图坐标和顶点色（透明度最后靠刀光贴图的 alpha 收边）。

in vec3 Position;
in vec4 Color;
in vec2 UV0;
in ivec2 UV2;
in vec3 Normal;

uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform sampler2D Sampler2;

out float vertexDistance;
out vec4 vertexColor;
out vec2 texCoord0;

vec4 sample_lightmap(sampler2D lightMap, ivec2 uv) {
    return texture(lightMap, clamp(uv / 256.0, vec2(0.5 / 16.0), vec2(15.5 / 16.0)));
}

void main() {
    vec4 viewPos = ModelViewMat * vec4(Position, 1.0);
    gl_Position = ProjMat * viewPos;

    vertexDistance = length(viewPos.xyz);
    // 不乘光照贴图：刀光是自己发光的，乘上去夜里会被压暗。
    vertexColor = Color * max(sample_lightmap(Sampler2, UV2), vec4(0.35, 0.35, 0.35, 1.0));
    texCoord0 = UV0;
}
