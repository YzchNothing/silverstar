#version 150

// 星空方块（star_shader_block）那套着色器搬过来的版本，用在刀光上。
//
// 原版做法：屏幕坐标反推一条视线，然后沿这条视线做体积步进——
// 每步把一个点做"折叠"迭代（p = abs(p)/dot(p,p) - formuparam，17 次），
// 迭代里累积的长度差就是星云密度；再叠暗物质遮蔽与距离衰减，
// 20 步串起来就是一条有纵深、有丝的星云。
//
// 我们的改动：ndc 直接用 gl_FragCoord 算（不需要往顶点传世界坐标）；
// 形状改用刀光贴图的 alpha；颜色乘刀的颜色。

#define iterations 17
#define formuparam 0.53
#define volsteps 20
#define stepsize 0.1
#define zoom 0.800
#define tile 0.850
#define speed 0.01
#define brightness 0.0015
#define darkmatter 0.100
#define distfading 0.730
#define saturation 0.850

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

mat4 rotationMatrix(vec3 axis, float angle) {
    axis = normalize(axis);
    float s = sin(angle);
    float c = cos(angle);
    float oc = 1.0 - c;

    return mat4(oc * axis.x * axis.x + c,           oc * axis.x * axis.y - axis.z * s,  oc * axis.z * axis.x + axis.y * s,  0.0,
    oc * axis.x * axis.y + axis.z * s,  oc * axis.y * axis.y + c,           oc * axis.y * axis.z - axis.x * s,  0.0,
    oc * axis.z * axis.x - axis.y * s,  oc * axis.y * axis.z + axis.x * s,  oc * axis.z * axis.z + c,           0.0,
    0.0,                                0.0,                                0.0,                                1.0);
}

void main() {
    vec2 ndc = (gl_FragCoord.xy / screenSize) * 2.0 - 1.0;

    vec2 uv = ndc * 0.5;

    float aspectRatio = screenSize.x / screenSize.y;
    vec2 displayUV = uv;
    displayUV.x *= aspectRatio;

    vec3 dir = vec3(displayUV * zoom, 1.0);
    float times = time * speed + 0.25;

    vec3 rayDir = normalize(dir);

    float cp = cos(pitch);
    float sp = sin(pitch);
    rayDir = vec3(
    rayDir.x,
    rayDir.y * cp - rayDir.z * sp,
    rayDir.y * sp + rayDir.z * cp);

    float cy = cos(yaw);
    float sy = sin(yaw);
    rayDir = vec3(
    rayDir.x * cy + rayDir.z * sy,
    rayDir.y,
    -rayDir.x * sy + rayDir.z * cy
    );

    dir = rayDir;

    float a1 = times * 0.3 + sin(times * 0.3) * 0.05;
    float a2 = times * 0.2 + cos(times * 0.7) * 0.05;

    vec3 axis1 = normalize(vec3(sin(times * 0.5), cos(times * 0.4), sin(times * 0.2)));
    vec3 axis2 = normalize(vec3(cos(times * 0.3), sin(times * 0.6), cos(times * 0.4)));

    mat4 rot1 = rotationMatrix(axis1, a1);
    mat4 rot2 = rotationMatrix(axis2, a2);

    dir = (rot1 * vec4(dir, 0.0)).xyz;
    dir = (rot2 * vec4(dir, 0.0)).xyz;

    vec3 from = vec3(1.0, 0.5, 0.5);
    from += vec3(times * 2.0, times, -2.0);

    from = (rot1 * vec4(from, 0.0)).xyz;
    from = (rot2 * vec4(from, 0.0)).xyz;

    float s = 0.1;
    float fade = 1.0;
    vec3 v = vec3(0.0);

    for (int r = 0; r < volsteps; r++) {
        vec3 p = from + s * dir * 0.5;
        p = abs(vec3(tile) - mod(p, vec3(tile * 2.0)));

        float pa = 0.0;
        float a = 0.0;
        for (int i = 0; i < iterations; i++) {
            p = abs(p) / dot(p, p) - formuparam;
            a += abs(length(p) - pa);
            pa = length(p);
        }

        float dm = max(0.0, darkmatter - a * a * 0.001);
        a *= a * a;
        if (r > 6) fade *= 1.0 - dm;

        v += fade;
        v += vec3(s, s * s, s * s * s * s) * a * brightness * fade;
        fade *= distfading;
        s += stepsize;
    }

    v = mix(vec3(length(v)), v, saturation);

    vec3 col = v * 0.06;

    float shape = starShape(texCoord0);
    float alpha = smoothstep(0.10, 0.55, shape) * opacity;
    if (alpha < 0.004) {
        discard;
    }

    fragColor = vec4(col, alpha);
}
