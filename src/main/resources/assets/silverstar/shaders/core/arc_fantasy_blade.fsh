#version 150

// 幻想方块（fantasy）那套：秘法涡流 chaos 着色器里 useType == 1 的分支——
// 一条带余弦色偏的光线步进云海（越往里颜色越发生相移，于是边缘自带彩边）。
//
// 移植时只改两处，算法本体一行没动：
//   1. 采样坐标沿用原来的屏幕坐标（`gl_FragCoord / screenSize`，−1~1），和方块上看到的一致；
//   2. 形状与不透明度接我们这边：alpha 来自刀光贴图的剪影，而不是固定的 1.0。

uniform float time;
uniform vec2 screenSize;
uniform float opacity;
uniform sampler2D Sampler0;
uniform sampler2D Sampler2;
// 渐隐带：刀刃这半在靠柄的一侧把云淡出去，让底下那层原版材质接上来。
// 顶点位置落在什么坐标系里由位姿矩阵决定（CPU 端已经烘进去了），所以不能直接读 vBladePos.x
// 当模型坐标用；这两份 uniform 是 CPU 用同一个位姿矩阵算出来的「模型原点」与「模型 +X 方向」。
in vec3 vBladePos;
uniform vec3 bladeOrigin;
uniform vec3 bladeAxis;
uniform float fadeFrom;
uniform float fadeTo;
// 第一人称专用开关：1 = 只在刀刃段（modelX ≤ 0）上云、到刀柄根部硬边断开。
// 理由写在 StarShaders.applyBladeAxis 的注释里：手模在 AFTER_LEVEL 之后才画，云挤不过去。


in vec2 texCoord0;
in vec4 vertexColor;

out vec4 fragColor;

vec4 cloudRaymarch(vec3 rayDir, float t) {
    vec4 O = vec4(0.0);

    float z = 0.0;
    float d = 0.0;
    float s = 0.0;

    for (int iter = 0; iter < 100; iter++) {
        vec3 p = z * rayDir;

        d = 5.0;
        for (int turbIter = 0; turbIter < 20; turbIter++) {
            if (d >= 200.0) break;

            p += 0.6 * sin(vec3(p.y, p.z, p.x) * d - 0.2 * t) / d;
            d += d;
        }

        s = 0.3 - abs(p.y);
        d = 0.005 + max(s, -s * 0.2) / 4.0;
        z += d;

        vec4 colorShift = cos(vec4(s / 0.07 + p.x + 0.5 * t - vec4(3.0, 4.0, 5.0, 0.0))) + 1.5;
        O += colorShift * exp(s / 0.1) / d;
    }

    return tanh(O * O / 4e8);
}

void main() {
    vec2 I = (gl_FragCoord.xy / screenSize) * 2.0 - 1.0;
    vec3 rayDir = normalize(vec3(I, 1.0));

    vec3 col = cloudRaymarch(rayDir, time).rgb;

    float shape = texture(Sampler0, texCoord0).a;
    float a = smoothstep(0.10, 0.55, shape) * opacity;
    // 把顶点位置投回模型空间，拿到「沿刀身长度」的坐标（模型单位，刃 -289 → 柄 +45.8）。
    // 除 dot(axis,axis) 是为了消掉位姿矩阵里的缩放，让 fadeFrom/fadeTo 始终是模型单位。
    float modelX = dot(vBladePos - bladeOrigin, bladeAxis) / max(dot(bladeAxis, bladeAxis), 1.0e-6);
    // fade：1 = 整片云，0 = 只剩底下那层原版材质。
    // 渐变带 = 刀柄（blade_damaged，x ∈ [−148.3, +45.8]，长 194.1）的中段到柄尾：
    // fadeFrom = −51.3 是柄的中点，fadeTo = +45.8 是柄的最尾端。
    // 所以刃（x ≤ 0）与柄的前半都满云，从柄中开始散，柄尾完全露出原版贴图。
    float fade = 1.0 - smoothstep(fadeFrom, fadeTo, modelX);
    // 第一人称不再硬切：手里那把刀的云改到 GUI 之前才画（StarDeferred.LATE_ENTRIES），
    // 压在手模前面，整条渐变跟第三人称完全一样。
    // 亮度跟着一起降，再乘不透明度——只降 alpha 的话，云的暗部原版贴图本来就差不多亮，
    // 混完看起来还是「一整块不透明」，观感上就成了被剪掉。这一行让它「一边变暗一边散」。
    col *= mix(0.35, 1.0, fade);
    a *= fade;
    if (a < 0.004) discard;

    fragColor = vec4(col, a);
}
