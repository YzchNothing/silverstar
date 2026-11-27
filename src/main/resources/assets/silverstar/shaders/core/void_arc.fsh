#version 150

// 刀光专用：黑底 + 细霓虹丝 + 深层星屑。
//
// 想法（选型讨论的结论）：刀光是一条很窄的弧，堆满彩色云团会立刻糊成一块。
// 所以底色压到极暗，亮的东西只留两样：
//   1) 交错的等高线状细丝——两条噪声场相减取零值处的脊线，天然又细又长，
//      顺着刀光的弧走，看起来像"空间被切开露出来的缝"；
//   2) 极细的星点——高频格子里撒的针尖大小亮点，给"深空"的颗粒感。
// 颜色走青 → 紫 → 白，最亮处白芯，边缘偏冷。

#define V_PI 3.14159265358979323846

uniform sampler2D Sampler0;
uniform sampler2D Sampler2;

uniform vec4 ColorModulator;
uniform float FogStart;
uniform float FogEnd;
uniform vec4 FogColor;

uniform float time;
uniform float externalScale;
uniform float opacity;
uniform float brightness;
uniform vec3 tint;

in float vertexDistance;
in vec4 vertexColor;
in vec2 texCoord0;
in vec4 normal;
in vec3 fPos;

out vec4 fragColor;

// ---------- 噪声 ----------

float hash11(float p) {
    p = fract(p * 0.1031);
    p *= p + 33.33;
    p *= p + p;
    return fract(p);
}

float hash31(vec3 p) {
    p = fract(p * vec3(0.1031, 0.1030, 0.0973));
    p += dot(p, p.yzx + 33.33);
    return fract((p.x + p.y) * p.z);
}

float vnoise(vec3 p) {
    vec3 i = floor(p);
    vec3 f = fract(p);
    f = f * f * (3.0 - 2.0 * f);

    float n000 = hash31(i + vec3(0.0, 0.0, 0.0));
    float n100 = hash31(i + vec3(1.0, 0.0, 0.0));
    float n010 = hash31(i + vec3(0.0, 1.0, 0.0));
    float n110 = hash31(i + vec3(1.0, 1.0, 0.0));
    float n001 = hash31(i + vec3(0.0, 0.0, 1.0));
    float n101 = hash31(i + vec3(1.0, 0.0, 1.0));
    float n011 = hash31(i + vec3(0.0, 1.0, 1.0));
    float n111 = hash31(i + vec3(1.0, 1.0, 1.0));

    float nx00 = mix(n000, n100, f.x);
    float nx10 = mix(n010, n110, f.x);
    float nx01 = mix(n001, n101, f.x);
    float nx11 = mix(n011, n111, f.x);
    float nxy0 = mix(nx00, nx10, f.y);
    float nxy1 = mix(nx01, nx11, f.y);
    return mix(nxy0, nxy1, f.z);
}

float fbm(vec3 p) {
    float total = 0.0;
    float amp = 0.5;
    for (int i = 0; i < 4; i++) {
        total += vnoise(p) * amp;
        p *= 2.03;
        amp *= 0.5;
    }
    return total;
}

vec4 linear_fog(vec4 inColor, float dist, float fogStart, float fogEnd, vec4 fogColor) {
    if (dist <= fogStart) {
        return inColor;
    }
    float fogValue = dist < fogEnd ? smoothstep(fogStart, fogEnd, dist) : 1.0;
    return vec4(mix(inColor.rgb, fogColor.rgb, fogValue * fogColor.a), inColor.a);
}

// 脊线：两个场相减，过零点附近留一条细线
float ridge(float a, float b, float width) {
    float d = abs(a - b);
    return 1.0 - smoothstep(0.0, width, d);
}

void main() {
    vec4 mask = texture(Sampler0, texCoord0);
    if (mask.a < 0.002) {
        discard;
    }

    vec3 p = fPos * (1.15 * max(externalScale, 0.05));
    float t = time;

    // 域扭曲：先拿一团低频噪声当流速场，让后面的丝自己拐弯
    vec3 warp = vec3(
        fbm(p * 0.80 + vec3(0.0, 0.0, t * 0.05)),
        fbm(p * 0.80 + vec3(4.7, 1.3, t * 0.05)),
        fbm(p * 0.80 + vec3(9.1, 7.7, t * 0.05))
    ) - 0.5;

    vec3 q = p + warp * 1.8;

    // 两组不同频率、不同流向的场，相减得到交错细丝
    float a = fbm(q * 1.6 + vec3(0.0, 0.0, t * 0.22));
    float b = fbm(q * 2.7 - vec3(t * 0.19, 0.0, 0.0));
    float line = ridge(a, b, 0.055);

    // 大尺度遮罩：只有一部分区域有丝，别铺满整条刀光
    float maskBig = smoothstep(0.42, 0.72, fbm(p * 0.55 + vec3(0.0, t * 0.03, 0.0)));
    line *= 0.25 + 0.75 * maskBig;

    // 亮度沿丝流动：像有光顺着纤维往前推
    float flow = 0.55 + 0.45 * sin((a * 6.0 + t * 1.6) * V_PI);
    line *= flow;

    // 颜色：青 → 紫 → 白芯
    float hue = fract(a * 1.7 + t * 0.03);
    vec3 cool = vec3(0.20, 0.78, 1.00);
    vec3 warm = vec3(0.62, 0.42, 1.00);
    vec3 ink = mix(cool, warm, hue);
    float core = smoothstep(0.72, 1.0, line);
    ink = mix(ink, vec3(0.92, 0.98, 1.00), core);

    // 深层星屑：高频格子里撒针尖亮点，越亮的地方星越多
    vec3 cellP = p * 42.0;
    vec3 cell = floor(cellP);
    vec3 inner = fract(cellP);
    float r = hash31(cell);
    vec3 starCenter = vec3(hash31(cell + 11.0), hash31(cell + 23.0), hash31(cell + 37.0));
    float starDist = length(inner - starCenter);
    float star = r > 0.955 ? smoothstep(0.16, 0.0, starDist) : 0.0;
    vec3 starCol = mix(vec3(1.0, 0.86, 0.70), vec3(0.72, 0.86, 1.0), hash31(cell + 51.0));

    // 底色压暗：刀光的主体仍是黑，亮的是丝和星
    vec3 col = ink * line * 1.75;
    col += starCol * star * 2.2;
    col += ink * 0.16;                      // 一层很淡的底光，让弧本身有形
    col += vec3(0.03, 0.05, 0.10) * 0.5;    // 一点点环境光，避免纯黑

    col *= tint * brightness;

    // 软收口，别过曝成一片白
    col = col / (1.0 + max(col - 0.95, 0.0) * 1.4);

    float alpha = mask.a * opacity * (0.55 + 0.45 * clamp(line + star, 0.0, 1.0));
    alpha *= vertexColor.a;
    alpha = min(alpha, 1.0);
    if (alpha < 0.004) {
        discard;
    }

    fragColor = linear_fog(vec4(col * vertexColor.rgb, alpha), vertexDistance, FogStart, FogEnd,
            vec4(FogColor.rgb, FogColor.a)) * ColorModulator;
}
