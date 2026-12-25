#version 330 core
out vec4 fragColor;
uniform float opacity;

void main() {
    vec4 color = vec4(1.0, 0.5, 0.25, opacity);
    if (opacity < 0.0) discard;
    fragColor = color;
    if (opacity < 0.5) return;
    fragColor.rgb *= 0.5;
}
