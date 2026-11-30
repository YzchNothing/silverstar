#version 150

// 天空方块（sky_block）那套着色器搬过来的版本，用在刀光上。
//
// 原版做法：屏幕坐标反推视线，把视线转成世界方向，然后沿视线走 100 步、
// 每步对三个倍频做"云密度"累减（噪声用一张 256×256 白噪声图查表），
// 云距离一旦变负就按天空色做一次散射叠加——结果是云的体积感、边缘发亮。
//
// 我们的改动：白噪声改用哈希函数现算（原版可选查表，这里关掉查表省一张贴图）、
// 去雾、形状用刀光贴图的 alpha、颜色乘刀的颜色。

#define NUM_STEPS 100
#define NUM_NOISE_OCTAVES 3
#define HEIGHT_OFFSET 1.25
#define WHITE_NOISE_GRID_SIZE 256.0

#define HASHSCALE1 443.8975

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

float hash12(vec2 p) {
    vec3 p3 = fract(vec3(p.xyx) * HASHSCALE1);
    p3 += dot(p3, p3.yzx + 19.19);
    return fract((p3.x + p3.y) * p3.z);
}

float BilinearInterpolateWhiteNoise(vec2 uv) {
    uv = fract(uv);

    vec2 uvPixels = uv * WHITE_NOISE_GRID_SIZE;
    vec2 uvFrac = uvPixels - floor(uvPixels);

    vec2 uvDiscreteFloor = floor(uvPixels) / WHITE_NOISE_GRID_SIZE;
    vec2 uvDiscreteCeil = ceil(uvPixels) / WHITE_NOISE_GRID_SIZE;

    float noise00 = hash12(vec2(uvDiscreteFloor.x, uvDiscreteFloor.y));
    float noise01 = hash12(vec2(uvDiscreteFloor.x, uvDiscreteCeil.y));
    float noise10 = hash12(vec2(uvDiscreteCeil.x, uvDiscreteFloor.y));
    float noise11 = hash12(vec2(uvDiscreteCeil.x, uvDiscreteCeil.y));

    float noise0_ = mix(noise00, noise01, uvFrac.y);
    float noise1_ = mix(noise10, noise11, uvFrac.y);

    return mix(noise0_, noise1_, uvFrac.x);
}

float RandomNumber(in vec3 position) {
    vec2 uv = (position.yz + ceil(position.x)) / float(NUM_STEPS);
    return BilinearInterpolateWhiteNoise(uv);
}

mat3 rotateY(float angle) {
    float c = cos(angle);
    float s = sin(angle);
    return mat3(
    c, 0.0, -s,
    0.0, 1.0, 0.0,
    s, 0.0, c
    );
}

mat3 rotateX(float angle) {
    float c = cos(angle);
    float s = sin(angle);
    return mat3(
    1.0, 0.0, 0.0,
    0.0, c, s,
    0.0, -s, c
    );
}

void main() {
    vec2 uv = (gl_FragCoord.xy / screenSize) * 2.0 - 1.0;

    float aspectRatio = screenSize.x / screenSize.y;
    uv.x *= aspectRatio;

    vec3 direction = normalize(vec3(uv.x, uv.y, 1.5));

    mat3 rotationMatrix = rotateY(-yaw) * rotateX(-pitch);
    direction = rotationMatrix * direction;

    vec3 skyColor;

    float heightFactor = direction.y;
    vec3 zenithColor = vec3(0.35, 0.6, 0.95);
    vec3 horizonColor = vec3(0.65, 0.8, 0.98);

    skyColor = mix(horizonColor, zenithColor, clamp(heightFactor * 0.5 + 0.5, 0.0, 1.0));

    vec3 pixelColor = skyColor;

    for (int rayStep = 0; rayStep < NUM_STEPS; ++rayStep) {
        vec3 position = 0.05 * float(NUM_STEPS - rayStep) * direction;

        position.xz += time * 0.05;

        float noiseScale = 0.55;

        float signedCloudDistance = position.y + HEIGHT_OFFSET;

        for (int octaveIndex = 0; octaveIndex < NUM_NOISE_OCTAVES; ++octaveIndex) {
            position *= 2.0;
            noiseScale *= 2.0;
            signedCloudDistance -= RandomNumber(position) / noiseScale;
        }

        if (signedCloudDistance < 0.0) {
            pixelColor = pixelColor
            + (pixelColor - 1.0 - signedCloudDistance * skyColor.zyx) * signedCloudDistance * 0.4;
        }
    }

    vec3 col = pixelColor;

    float shape = starShape(texCoord0);
    float alpha = smoothstep(0.10, 0.55, shape) * opacity;
    if (alpha < 0.004) {
        discard;
    }

    fragColor = vec4(col, alpha);
}
