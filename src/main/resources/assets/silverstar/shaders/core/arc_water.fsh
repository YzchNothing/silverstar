#version 150

// 水方块（water_block）那套着色器搬过来的版本，用在刀光上。
//
// 原版做法：把视线方向转成世界方向，然后在这个方向上叠三层二维水纹
// （getWaterLayer = 迭代 5 次的平流 + 尖峰，逐层换尺度/时间偏移/强度），
// 于是水面是"朝你看的方向流动"的——转头时水纹会整体滑过去。
//
// 我们的改动：不取光照贴图、不做雾；形状改用刀光贴图的 alpha；颜色乘刀的颜色。

#define M_PI 3.1415926535897932384626433832795
#define TAU 6.28318530718
#define MAX_ITER 5

const float EVOLUTION_SPEED = 2.0;
const float DETAIL_SCALE_1 = 8.0;
const float DETAIL_SCALE_2 = 7.0;
const float DETAIL_SCALE_3 = 2.0;

uniform sampler2D Sampler0;
uniform vec4  ColorModulator;
uniform float time;
uniform vec2  screenSize;
uniform float yaw;
uniform float pitch;
uniform float opacity;
uniform vec3  tint;

in float vertexDistance;
in vec4  vertexColor;
in vec2  texCoord0;
in vec4  normal;
in vec3  fPos;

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

vec3 getWaterLayer(vec3 rayDirection, float iTime, float scale, float timeOffset, float intensity) {
    float rawu = 0.5 + (atan(rayDirection.z, rayDirection.x) / (2.0 * M_PI));
    float rawv = 0.5 + (asin(rayDirection.y) / M_PI);

    vec2 uv = vec2(rawu, rawv) * scale;

    float smoothTime = iTime * EVOLUTION_SPEED + timeOffset;
    float timeVar = smoothTime + 23.0;

    vec2 p = mod(uv * TAU, TAU) - 250.0;
    vec2 i = vec2(p);
    float c = 1.0;
    float inten = 0.005 * intensity;

    for (int n = 0; n < MAX_ITER; n++) {
        float t = timeVar * (1.0 - (3.5 / float(n + 1)));
        i = p + vec2(cos(t - i.x) + sin(t + i.y), sin(t - i.y) + cos(t + i.x));
        c += 1.0 / length(vec2(p.x / (sin(i.x + t) / inten), p.y / (cos(i.y + t) / inten)));
    }
    c /= float(MAX_ITER);
    c = 1.17 - pow(c, 1.4);
    return vec3(pow(abs(c), 8.0));
}

vec3 getWaterColor(vec3 rayDirection, float iTime) {
    vec3 layer1 = getWaterLayer(rayDirection, iTime, DETAIL_SCALE_1, 0.0, 1.0);
    vec3 layer2 = getWaterLayer(rayDirection, iTime, DETAIL_SCALE_2, 50.0, 1.0);
    vec3 layer3 = getWaterLayer(rayDirection, iTime, DETAIL_SCALE_3, 100.0, 0.9);

    vec3 finalLayer = layer1 * 0.5 + layer2 * 0.3 + layer3 * 0.2;

    vec3 colour = clamp(finalLayer + vec3(0.0, 0.35, 0.5), 0.0, 1.0);

    float colorVariation = sin(iTime * 0.3) * 0.1;
    colour.g += colorVariation;
    colour.b += colorVariation * 0.5;

    return colour;
}

void main() {
    vec4 dir = normalize(vec4(-fPos, 0.0));

    float sb = sin(pitch);
    float cb = cos(pitch);
    dir = normalize(vec4(dir.x, dir.y * cb - dir.z * sb, dir.y * sb + dir.z * cb, 0.0));

    float sa = sin(-yaw);
    float ca = cos(-yaw);
    dir = normalize(vec4(dir.z * sa + dir.x * ca, dir.y, dir.z * ca - dir.x * sa, 0.0));

    vec3 waterColor = getWaterColor(normalize(dir.xyz), time * EVOLUTION_SPEED);

    vec3 col = waterColor;

    float shape = starShape(texCoord0);
    float a = smoothstep(0.10, 0.55, shape) * opacity;
    if (a < 0.004) {
        discard;
    }

    fragColor = vec4(col, a);
}
