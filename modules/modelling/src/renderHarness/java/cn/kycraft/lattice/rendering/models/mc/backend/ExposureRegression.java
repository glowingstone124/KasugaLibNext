package cn.kycraft.lattice.rendering.models.mc.backend;

import cn.kycraft.lattice.rendering.output.camera.CameraExposure;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;

import static cn.kycraft.lattice.rendering.models.mc.backend.GlFixture.*;

/** Compare production GPU metering and adaptation with analytic camera readings. */
final class ExposureRegression {
    private static final String SHADER = "/assets/lattice/shaders/core/exposure/adapt";

    static void run() throws Exception {
        try (GlFixture gl = new GlFixture()) {
            int program = gl.program(resource(SHADER + ".vsh"), resource(SHADER + ".fsh"));
            int attribute = GL20.glGetAttribLocation(program, "Position");
            int buffer = GL15.glGenBuffers();
            try {
                GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, buffer);
                GL15.glBufferData(GL15.GL_ARRAY_BUFFER, new float[]{0, 0, 0, 2, 0, 0, 0, 2, 0}, GL15.GL_STATIC_DRAW);
                GL20.glEnableVertexAttribArray(attribute);
                GL20.glVertexAttribPointer(attribute, 3, GL11.GL_FLOAT, false, 0, 0L);
                GL20.glUseProgram(program);
                integer(program, "Scene", 0);
                integer(program, "Exposure", 1);
                GL20.glUniform3f(GL20.glGetUniformLocation(program, "Meter"), -2, -6, 3);
                test(gl, program, false);
                test(gl, program, true);
                noError("auto exposure");
            } finally {
                GL20.glUseProgram(0);
                GL20.glDisableVertexAttribArray(attribute);
                GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, 0);
                GL15.glDeleteBuffers(buffer);
            }
        }
    }

    private static void test(GlFixture gl, int program, boolean srgb) {
        CameraExposure.Settings settings = new CameraExposure.Settings(.25, -6, 3, .125, .5);
        CameraExposure camera = new CameraExposure(settings);
        integer(program, "Srgb", srgb ? 1 : 0);
        int previous = gl.texture(GL30.GL_RGBA32F, GL11.GL_RGBA, 1, 1, new float[]{32, 0, 0, 1});
        double[] levels = srgb ? new double[]{.25, .5, .005, 0} : new double[]{.25, 4, 0, 64};
        long step = 125_000_000L;
        for (int i = 0; i < levels.length; i++) {
            double red = 2 * levels[i], green = levels[i], blue = .5 * levels[i];
            // One unlit pixel and one coloured pixel. The two alphas must not bias metering.
            double mean = .5 * (.2126 * red + .7152 * green + .0722 * blue);
            double gain = camera.update(mean, i * step);
            int scene = gl.texture(GL30.GL_RGBA32F, GL11.GL_RGBA, 2, 1,
                    new float[]{0, 0, 0, .25f, encode(red, srgb), encode(green, srgb), encode(blue, srgb), .75f});
            int next = gl.texture(GL30.GL_RGBA32F, GL11.GL_RGBA, 1, 1, null);
            gl.framebuffer(next, 0);
            GL11.glViewport(0, 0, 1, 1);
            bindTexture(0, scene);
            bindTexture(1, previous);
            integer(program, "Metering", 1);
            GL20.glUniform2f(GL20.glGetUniformLocation(program, "Response"),
                    i == 0 ? -1 : (float)settings.response(step, true), (float)settings.response(step, false));
            draw();
            float[] meter = read(1, 1, GL11.GL_RGBA, 4);
            expect(meter[0], camera.ev(), .0001, "Adapted EV");
            expect(meter[1], gain, .0001, "Linear multiplier");
            int output = gl.texture(GL30.GL_RGBA32F, GL11.GL_RGBA, 2, 1, null);
            gl.framebuffer(output, 0);
            GL11.glViewport(0, 0, 2, 1);
            bindTexture(0, scene);
            bindTexture(1, next);
            integer(program, "Metering", 0);
            draw();
            float[] result = read(2, 1, GL11.GL_RGBA, 4);
            expect(result[0], 0, 1e-6, "Zero input");
            expect(result[3], .25, 1e-6, "Dark pixel alpha");
            expect(result[4], encode(red * gain, srgb), .0002, "Exposed red");
            expect(result[5], encode(green * gain, srgb), .0002, "Exposed green");
            expect(result[6], encode(blue * gain, srgb), .0002, "Exposed blue");
            expect(result[7], .75, 1e-6, "Light pixel alpha");
            previous = next;
        }
    }

    private static float encode(double value, boolean srgb) {
        if (!srgb) return (float)value;
        return (float)(value < .0031308 ? 12.92 * value : 1.055 * Math.pow(value, 1 / 2.4) - .055);
    }
}
