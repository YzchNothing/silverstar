#version 150

// 左手手臂的“幻想体积云”顶点着色器。
//
// 这里是逐字照抄秘法涡流 fantasy_block.vsh（作者 Luoee 已授权），只做了一处删减：
// 去掉 ChunkOffset —— 方块渲染要补区块偏移，我们画的是实体部件，坐标已经是世界坐标。
//
// 关键只有一行：fPos = 视空间坐标。片元着色器靠它反推出“这条视线在世界里的方向”，
// 所以六个面才会看到同一片云（详见 cosmic_arm_fantasy.fsh 的注释）。

in vec3 Position;
in vec4 Color;
in vec2 UV0;
in ivec2 UV2;
in vec3 Normal;

uniform mat4 ModelViewMat;
uniform mat4 ProjMat;

out vec4 vertexColor;
out vec2 texCoord0;
out vec2 texCoord2;
out vec3 normal;
out vec4 screenPos;
out vec3 fPos;

void main() {
    vec4 viewPos = ModelViewMat * vec4(Position, 1.0);
    gl_Position = ProjMat * viewPos;
    fPos = viewPos.xyz;

    vertexColor = Color;
    texCoord0 = UV0;
    texCoord2 = UV2;
    normal = Normal;
    screenPos = gl_Position;
}
