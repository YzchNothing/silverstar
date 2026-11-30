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
    if (a < 0.004) discard;

    fragColor = vec4(col, a);
}
