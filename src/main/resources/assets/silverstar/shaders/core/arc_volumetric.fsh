#version 150

// 体积方块（volumetric_block）那套着色器搬过来的副本，用在刀光上。
//
// 原版做法：沿视线做 80 步体积步进，每步用"点积噪声"（dot(cos(GOLD*p), sin(PHI*p*GOLD))）
// 估密度、按密度前进，再用一层低频噪声把颜色场拧歪，最后 cos(colorField*colorMod)
// 叠出那种缠成丝带的彩条，过一遍 ACES 色调映射。
//
// 我们的改动：noiseType/colorType/scale 原版是 uniform（方块 UI 可调），这里固定成
// 默认值；去雾、不取光照贴图；形状用刀光贴图的 alpha；颜色乘刀的颜色。

#define PHI 1.618033988
#define STEPS 80

#define COLOR_WARP 0.4
#define WARP_FREQ 0.2

const int   NOISE_TYPE = 0;
const int   COLOR_TYPE = 0;
const float SCALE      = 1.0;

uniform sampler2D Sampler0;
uniform vec4  ColorModulator;
uniform float time;
uniform vec2  screenSize;
uniform float yaw;
uniform float pitch;
uniform float opacity;
uniform vec3  tint;

in vec4 vertexColor;
in vec2 texCoord0;
in vec3 fPos;

out vec4 fragColor;

// 刀光的「形状 + 浓淡」两个采样。这里的 Sampler0 就是原版那次刀光自己要用的一张贴图：
//   alpha = 真正的轮廓（我们的内容因此被裁成同样的月牙 / 剑形 / 环）
//   亮度  = 中芯厚、边缘薄的那层明暗（拿来给内容做浓淡，否则就是一片均匀的白）
float starShape(vec2 uv) {
    return texture(Sampler0, uv).a;
}

float starWeight(vec2 uv) {
    vec4 s = texture(Sampler0, uv);
    return clamp(max(s.r, max(s.g, s.b)), 0.0, 1.0);
}

// 统一收曝光：先乘系数，再用一条软肩把 1.0 附近的死白压回来。
// 刀光走加法混合、没有上限，密集处不加这个必然爬成白块。
vec3 starExpose(vec3 col, float exposure) {
    col *= exposure;
    return col / (1.0 + max(col - 0.70, 0.0) * 1.8);
}

vec3 aces(vec3 color) {
    mat3 m1 = mat3(
    0.59719, 0.07600, 0.02840,
    0.35458, 0.90834, 0.13383,
    0.04823, 0.01566, 0.83777
    );
    mat3 m2 = mat3(
    1.60475, -0.10208, -0.00327,
    -0.53108,  1.10813, -0.07276,
    -0.07367, -0.00605,  1.07602
    );
    vec3 v = m1 * color;
    vec3 a = v * (v + 0.0245786) - 0.000090537;
    vec3 b = v * (0.983729 * v + 0.4329510) + 0.238081;

    return m2 * (a / b);
}

float dotNoise(vec3 p) {
    const mat3 GOLD = mat3(
    -0.571464913, +0.814921382, +0.096597072,
    -0.278044873, -0.303026659, +0.911518454,
    +0.772087367, +0.494042493, +0.399753815);

    return dot(cos(GOLD * p), sin(PHI * p * GOLD));
}

float hash13(vec3 p3) {
    p3 = fract(p3 * 0.1031);
    p3 += dot(p3, p3.zyx + 31.32);
    return fract((p3.x + p3.y) * p3.z);
}

float valueNoise(vec3 p) {
    vec3 i = floor(p);
    vec3 f = fract(p);
    vec3 u = f * f * f * (f * (f * 6.0 - 15.0) + 10.0);

    float c000 = hash13(i + vec3(0.0, 0.0, 0.0));
    float c100 = hash13(i + vec3(1.0, 0.0, 0.0));
    float c010 = hash13(i + vec3(0.0, 1.0, 0.0));
    float c110 = hash13(i + vec3(1.0, 1.0, 0.0));
    float c001 = hash13(i + vec3(0.0, 0.0, 1.0));
    float c101 = hash13(i + vec3(1.0, 0.0, 1.0));
    float c011 = hash13(i + vec3(0.0, 1.0, 1.0));
    float c111 = hash13(i + vec3(1.0, 1.0, 1.0));

    float x00 = mix(c000, c100, u.x);
    float x10 = mix(c010, c110, u.x);
    float x01 = mix(c001, c101, u.x);
    float x11 = mix(c011, c111, u.x);
    float y0 = mix(x00, x10, u.y);
    float y1 = mix(x01, x11, u.y);

    return mix(y0, y1, u.z) * 2.0 - 1.0;
}

float sampleNoise(vec3 p) {
    if (NOISE_TYPE == 1) {
        return valueNoise(p) * 3.0;
    }
    return dotNoise(p);
}

void main() {
    vec4 dir = normalize(vec4(-fPos, 0.0));

    float sb = sin(pitch);
    float cb = cos(pitch);
    dir = normalize(vec4(dir.x, dir.y * cb - dir.z * sb, dir.y * sb + dir.z * cb, 0.0));

    float sa = sin(-yaw);
    float ca = cos(-yaw);
    dir = normalize(vec4(dir.z * sa + dir.x * ca, dir.y, dir.z * ca - dir.x * sa, 0.0));

    vec3 rayDir = normalize(dir.xyz);

    vec3 p = vec3(0.0, 0.0, time * 10.0);
    p += rayDir * 0.1;

    vec3 colorMod = vec3(6.0, 1.0, 1.0);
    vec3 l = vec3(0.0);

    for (int i = 0; i < STEPS; i++) {
        float n = sampleNoise(p * SCALE);

        float s = 0.02 + abs(n) * 0.3;
        p += rayDir * s;

        float warp = dotNoise(p * WARP_FREQ) * COLOR_WARP;
        float colorField = p.z + warp;

        l += cos(colorField * colorMod) * 1e2;
    }

    vec3 col = pow(aces(l * l / 1e7), vec3(1.0 / 2.2));

    if (COLOR_TYPE >= 1) {
        float lum = dot(col, vec3(0.2126, 0.7152, 0.0722));
        col = vec3(lum);
    }

    if (COLOR_TYPE == 2) {
        col = max(col, vec3(1.0 / 255.0));
    }

    float shape = starShape(texCoord0);
    float alpha = smoothstep(0.10, 0.55, shape) * opacity;
    if (alpha < 0.004) {
        discard;
    }

    fragColor = vec4(col, alpha);
}
