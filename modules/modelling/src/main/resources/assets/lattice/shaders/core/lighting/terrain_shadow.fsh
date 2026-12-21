#version 150

out vec4 fragColor;

void main() {
    // The solid layer stores linear, apex-relative depth for both terrain and model casters.
    fragColor = vec4(1.0 / gl_FragCoord.w, 1.0, 0.0, 1.0);
}
