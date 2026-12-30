#version 150

uniform sampler2D Scene;
uniform sampler2D Exposure;
uniform int Metering;
uniform int Srgb;
uniform vec3 Meter;     // log2(key), min EV, max EV
uniform vec2 Response;  // darkening and brightening weights, negative x starts a shot
in vec2 texCoord;
out vec4 fragColor;

vec3 decode(vec3 rgb) {
    if (Srgb == 0) return rgb;
    return mix(rgb / 12.92, pow((max(rgb, vec3(0.0)) + 0.055) / 1.055, vec3(2.4)),
               greaterThan(rgb, vec3(0.04045)));
}

vec3 encode(vec3 rgb) {
    if (Srgb == 0) return rgb;
    return mix(rgb * 12.92, 1.055 * pow(max(rgb, vec3(0.0)), vec3(1.0 / 2.4)) - 0.055,
               greaterThan(rgb, vec3(0.0031308)));
}

float meter() {
    const int size = 16;
    ivec2 dims = textureSize(Scene, 0);
    vec3 total = vec3(0.0);
    for (int y = 0; y < size; ++y) {
        for (int x = 0; x < size; ++x) {
            ivec2 p = (ivec2(x, y) * 2 + 1) * dims / (size * 2);
            total += max(decode(texelFetch(Scene, p, 0).rgb), vec3(0.0));
        }
    }
    float mean = dot(total / float(size * size), vec3(0.2126, 0.7152, 0.0722));
    float target = mean > 0.0 ? clamp(Meter.x - log2(mean), Meter.y, Meter.z) : Meter.z;
    if (Response.x < 0.0) return target;
    float last = texelFetch(Exposure, ivec2(0), 0).r;
    return mix(last, target, target < last ? Response.x : Response.y);
}

void main() {
    if (Metering != 0) {
        float ev = meter();
        fragColor = vec4(ev, exp2(ev), 0.0, 1.0);
        return;
    }
    vec4 pixel = texture(Scene, texCoord);
    float gain = texelFetch(Exposure, ivec2(0), 0).g;
    fragColor = vec4(encode(decode(pixel.rgb) * gain), pixel.a);
}
