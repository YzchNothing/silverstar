#version 150

uniform sampler2D Sampler0;
uniform vec4 ColorModulator;

in vec4 vertexColor;
in vec2 texCoord;

out vec4 fragColor;

void main() {
    // 贴图只提供形状（alpha），颜色一律走顶点色——这样同一条描边可以随时改色。
    vec4 shape = texture(Sampler0, texCoord);
    fragColor = vec4(vertexColor.rgb, vertexColor.a * shape.a) * ColorModulator;
}
