#version 150

// 剑身本体 + 油膜彩虹。
// 这一层是**替代**原版贴图那一层来画的：Sampler0 就是原版物品图集，
// 所以先用它拿到钻石剑原本的颜色与轮廓，再把彩虹流光混进去。
// 形状因此天然与原版一致，不需要额外的遮罩，也不会有深度打架的问题。
//
// 物品坐标是 0~1 的方块空间，剑身沿 (x+y) 那条对角线躺着：
// 沿剑方向用 along = (x+y)/2，横向距离用 across = x-y。

uniform sampler2D Sampler0;

uniform vec4  ColorModulator;
uniform float time;
uniform float opacity;
uniform vec4  tint;

in vec4 vertexColor;
in vec2 texCoord0;
in vec3 fPos;
in vec3 mPos;

out vec4 fragColor;

float hash31(vec3 p) {
    p = fract(p * 0.3183099 + vec3(0.1, 0.2, 0.3));
    p *= 17.0;
    return fract(p.x * p.y * p.z * (p.x + p.y + p.z));
}

float noise3(vec3 x) {
    vec3 i = floor(x);
    vec3 f = fract(x);
    f = f * f * (3.0 - 2.0 * f);
    return mix(
        mix(mix(hash31(i + vec3(0.0, 0.0, 0.0)), hash31(i + vec3(1.0, 0.0, 0.0)), f.x),
            mix(hash31(i + vec3(0.0, 1.0, 0.0)), hash31(i + vec3(1.0, 1.0, 0.0)), f.x), f.y),
        mix(mix(hash31(i + vec3(0.0, 0.0, 1.0)), hash31(i + vec3(1.0, 0.0, 1.0)), f.x),
            mix(hash31(i + vec3(0.0, 1.0, 1.0)), hash31(i + vec3(1.0, 1.0, 1.0)), f.x), f.y),
        f.z);
}

vec3 hsv2rgb(vec3 c) {
    vec3 k = clamp(abs(fract(c.xxx + vec3(0.0, 2.0 / 3.0, 1.0 / 3.0)) * 6.0 - 3.0) - 1.0, 0.0, 1.0);
    return c.z * mix(vec3(1.0), k, c.y);
}

void main() {
    vec4 base = texture(Sampler0, texCoord0) * vertexColor;
    if (base.a < 0.05) {
        discard;
    }

    float along = (mPos.x + mPos.y) * 0.5;   // 0（握把端）→ 1（刀尖）
    float across = mPos.x - mPos.y;          // 剑身中线 = 0

    // 色相沿剑身循环，并缓慢流动；加一点噪声让它像油膜那样不完全规整
    float wobble = 0.18 * noise3(vec3(along * 5.0, across * 5.0, time * 0.25));
    float hue = fract(along * 2.2 + time * 0.09 + wobble);
    vec3 rainbow = hsv2rgb(vec3(hue, 0.96, 1.0));

    // 细条纹：油膜的层次感
    float band = 0.5 + 0.5 * sin((along * 22.0 - time * 1.1) * 6.2831853);
    rainbow *= 0.62 + 0.62 * band;

    // 白芯：贴着剑身中线的一条亮带，越靠近刀尖越亮越白
    float core = 1.0 - smoothstep(0.018, 0.080, abs(across));
    core *= 0.50 + 0.50 * smoothstep(0.10, 0.92, along);

    // 彩虹只覆盖原贴图不透明的部分；原贴图偏暗的地方保留一点底色，
    // 这样剑的形体还看得见，不至于变成一根纯发光的棒子。
    float coverage = 0.62 + 0.38 * smoothstep(0.06, 0.55, dot(base.rgb, vec3(0.299, 0.587, 0.114)));
    vec3 col = mix(base.rgb, rainbow, coverage * 0.85);
    col = mix(col, vec3(1.0), core);
    col *= 1.0 + core * 1.7;                 // 把芯烧成白

    // 边缘稍微偏冷一点，看起来像玻璃边
    float edge = smoothstep(0.10, 0.20, abs(across));
    col = mix(col, col * vec3(0.80, 0.95, 1.15), edge * 0.6);

    float alpha = base.a * opacity * (0.85 + 0.15 * core);
    fragColor = vec4(col * 1.05, alpha) * ColorModulator;
}
