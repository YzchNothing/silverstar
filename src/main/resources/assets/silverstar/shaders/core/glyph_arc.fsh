#version 150

// 刀光：星屑层。
//
// 这套是照 Luoee 的写法移植的（已获授权，署名写在 mods.toml）：
// 把刀光平面按固定比例切成 16×16 的格子，每层挑一个字形、随机旋转/翻转、染色，
// 叠 12 层，每层速度略不同，颜色在紫红区间里换。
// 我们自己改的部分：字形图集是我们拼的一张（10 列 × 4 行，每列原来的竖排四颗），
// 所以 UV 直接按列算，不再走 40 个 mat2 uniform；另外把颜色与亮度接到我们的 tint/brightness 上。

uniform sampler2D Sampler0;   // 形状：刀光的 alpha
uniform sampler2D Sampler1;   // 字形图集 160x64（10 列，每列 16 宽 64 高，竖排 4 个字形）
uniform sampler2D Sampler2;   // lightmap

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

const int PLANE_LAYERS = 12;
const int UV_TILES = 16;
const int COSMIC_COUNT = 10;
const int COSMIC_OUT_OF = 81;

float rand(vec2 co) {
    return fract(sin(dot(co, vec2(12.9898, 78.233))) * 43758.5453);
}

vec2 hash2(float seed) {
    return vec2(rand(vec2(seed, 1.0)), rand(vec2(seed, 2.0)));
}

vec4 linear_fog(vec4 inColor, float dist, float fogStart, float fogEnd, vec4 fogColor) {
    if (dist <= fogStart) {
        return inColor;
    }
    float fogValue = dist < fogEnd ? smoothstep(fogStart, fogEnd, dist) : 1.0;
    return vec4(mix(inColor.rgb, fogColor.rgb, fogValue * fogColor.a), inColor.a);
}

void main() {
    vec4 mask = texture(Sampler0, texCoord0);
    if (mask.a < 0.004) {
        discard;
    }

    vec2 planeUV = texCoord0;
    vec2 scrollDir = normalize(vec2(0.2, 1.0));

    vec3 starA = vec3(0.42, 0.20, 0.62);
    vec3 starB = vec3(0.30, 0.62, 0.95);

    vec3 col = vec3(0.055, 0.060, 0.085);

    for (int i = 0; i < PLANE_LAYERS; i++) {
        float layerSeed = float(i) * 27.0 + 11.0;

        float speed = 0.010 + rand(vec2(layerSeed, 3.7)) * 0.012;
        float scale = (12.0 + float(i) * 6.0) * max(externalScale, 0.05);
        vec2 offset = hash2(layerSeed) * 10.0;

        vec2 uvL = planeUV * scale + offset + scrollDir * time * speed;
        float u = uvL.x;
        float v = uvL.y;

        int tu = int(mod(floor(u * float(UV_TILES)), float(UV_TILES)));
        int tv = int(mod(floor(v * float(UV_TILES)), float(UV_TILES)));
        int position = ((171 * tu) + (489 * tv) + (303 * (i + 31)) + 17209) ^ 10086;
        int symbol = int(mod(float(position), float(COSMIC_OUT_OF)));
        int rotation = int(mod(pow(float(tu), float(tv)) + float(tu) + 3.0 + float(tv * i), 8.0));
        bool flip = false;
        if (rotation >= 4) {
            rotation -= 4;
            flip = true;
        }

        if (symbol >= 0 && symbol < COSMIC_COUNT) {
            float ru = clamp(mod(u, 1.0) * float(UV_TILES) - float(tu), 0.0, 1.0);
            float rv = clamp(mod(v, 1.0) * float(UV_TILES) - float(tv), 0.0, 1.0);
            if (flip) {
                ru = 1.0 - ru;
            }

            float oru = ru;
            float orv = rv;
            if (rotation == 1) {
                oru = 1.0 - rv;
                orv = ru;
            } else if (rotation == 2) {
                oru = 1.0 - ru;
                orv = 1.0 - rv;
            } else if (rotation == 3) {
                oru = rv;
                orv = 1.0 - ru;
            }

            float column = float(symbol) / float(COSMIC_COUNT);
            vec2 glyphUV = vec2(column + oru / float(COSMIC_COUNT), orv);
            vec4 glyph = texture(Sampler1, glyphUV);

            float a = max(glyph.r, glyph.a) * float(i + 1) / float(PLANE_LAYERS);

            float pick = fract(rand(vec2(float(tu) + layerSeed, float(tv) - layerSeed)));
            vec3 starColor = (pick < 0.5) ? starA : starB;

            col += starColor * a;
            // 最亮的几层带一点冷白，免得整片都紫
            col += vec3(0.55, 0.72, 1.00) * a * a * float(i) / float(PLANE_LAYERS) * 0.9;
        }
    }

    col *= tint * brightness;
    col = col / (1.0 + max(col - 0.95, 0.0) * 1.3);

    float alpha = mask.a * opacity;
    alpha *= vertexColor.a;
    alpha = min(alpha, 1.0);
    if (alpha < 0.004) {
        discard;
    }

    fragColor = linear_fog(vec4(col * vertexColor.rgb, alpha), vertexDistance, FogStart, FogEnd,
            vec4(FogColor.rgb, FogColor.a)) * ColorModulator;
}
