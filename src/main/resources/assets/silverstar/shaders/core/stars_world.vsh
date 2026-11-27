#version 150

// 刀刃/刀光专用：和 stars.vsh 一模一样，只有 fPos 不同。
// 刀刃的几何相对相机是固定的（拿在手里、或者重放时的位姿都是相机空间），
// 所以 stars.vsh 的 fPos = 视空间坐标 → 转头时星空跟着刀一起转，星星像焊在刀面上。
// 这里用 viewToWorld（逆相机旋转）把方向拧回世界系，转头时星空就从刀身上滑过去。

in vec3 Position;
in vec4 Color;
in vec2 UV0;
in ivec2 UV2;
in vec3 Normal;

uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform mat4 viewToWorld;
uniform sampler2D Sampler2;

out float vertexDistance;
out vec4 vertexColor;
out vec2 texCoord0;
out vec4 normal;
out vec3 fPos;

vec4 sample_lightmap(sampler2D lightMap, ivec2 uv) {
    return texture(lightMap, clamp(uv / 256.0, vec2(0.5 / 16.0), vec2(15.5 / 16.0)));
}

void main() {
    vec4 viewPos = ModelViewMat * vec4(Position, 1.0);
    gl_Position = ProjMat * viewPos;

    vertexDistance = length(viewPos.xyz);
    vertexColor = Color * sample_lightmap(Sampler2, UV2);
    texCoord0 = UV0;
    normal = ProjMat * ModelViewMat * vec4(Normal, 0.0);
    // 只要方向，不要平移：星空球以相机为球心，采样方向与相机位置无关
    fPos = (viewToWorld * vec4(viewPos.xyz, 0.0)).xyz;
}
