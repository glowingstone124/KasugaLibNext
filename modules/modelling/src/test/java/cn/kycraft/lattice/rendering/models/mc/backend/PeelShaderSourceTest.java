package cn.kycraft.lattice.rendering.models.mc.backend;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

class PeelShaderSourceTest {
    private static String read(String path) throws IOException {
        try (InputStream resource = PeelShaderSourceTest.class.getResourceAsStream(path)) {
            assertNotNull(resource, path);
            return new String(resource.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    void lightingCanDeclareBeforeMainAndShadeInsideTerrainInEitherOrder() throws IOException {
        String terrain = read("/shaders/peel/terrain.fsh");
        String first = PeelShaderSource.wrap(addLighting(terrain));
        String last = addLighting(PeelShaderSource.wrap(terrain));
        for (String shader : new String[]{first, last}) {
            int declaration = shader.indexOf("vec3 applyLighting(");
            int use = shader.indexOf("applyLighting(color.rgb)");
            int output = shader.indexOf("fragColor = color;");
            assertTrue(declaration >= 0 && declaration < use && use < output,
                    "The lighting helper must be visible at the original color assignment");
        }
    }

    private static String addLighting(String source) throws IOException {
        int main = source.indexOf("void main()");
        int output = source.indexOf("    fragColor = color;");
        assertTrue(main >= 0 && main < output, "The entry must precede the original color assignment");
        return source.substring(0, main) + read("/shaders/peel/lighting.glsl")
                + source.substring(main, output) + read("/shaders/peel/shade.glsl") + source.substring(output);
    }

    @Test
    void ignoresCommentsAndPrototypesWhenFindingTheEntry() throws IOException {
        String source = read("/shaders/peel/entry.fsh");
        String wrapped = PeelShaderSource.wrap(source);
        assertTrue(wrapped.startsWith(source.substring(0, source.indexOf("void /* entry */"))));
        assertTrue(wrapped.endsWith(source.substring(source.indexOf(" (void)"))));
        assertTrue(wrapped.contains("gl_FragDepth = gl_FragCoord.z;"));
    }

    @Test
    void earlyReturnResumesPeelProcessingAndDiscardStaysInTheOriginalBody() throws IOException {
        String source = read("/shaders/peel/terrain.fsh");
        String wrapped = PeelShaderSource.wrap(source);
        assertTrue(wrapped.startsWith(source.substring(0, source.indexOf("void main()"))));
        assertTrue(wrapped.endsWith(source.substring(source.indexOf('{'))));
        int prototype = wrapped.indexOf("void ksg_original_main();");
        int main = wrapped.indexOf("void main()");
        assertTrue(prototype >= 0 && prototype < main, "The original entry must be declared before the wrapper calls it");
        int call = wrapped.indexOf("ksg_original_main();", main);
        int premultiply = wrapped.indexOf("fragColor.rgb *= fragColor.a");
        int body = wrapped.indexOf("void ksg_original_main() {", main);
        assertTrue(main >= 0 && main < call && call < premultiply && premultiply < body);
        assertTrue(wrapped.contains("gl_FragCoord.z <= texelFetch(ksg_PeelPrevious"));
        assertTrue(wrapped.contains("gl_FragCoord.z > texelFetch(ksg_PeelScene"));
        assertTrue(wrapped.contains("fragColor.rgb *= fragColor.a"));
        assertTrue(wrapped.contains("texelFetch(ksg_PeelCoverage, pixel, 0).a >= 1.0"));
        assertTrue(wrapped.contains("ksg_PeelEnabled == 3 && texelFetch(ksg_PeelFootprint, pixel, 0).r > 0.0"));
        assertTrue(wrapped.contains("texelFetch(ksg_PeelFootprint, pixel, 0).r == 0.0"));
        // Ordinary terrain outside the footprint must keep straight alpha.
        assertTrue(wrapped.contains("if (ksg_PeelEnabled == 1) {\n        if (fragColor.a"));
        assertEquals(wrapped, PeelShaderSource.wrap(wrapped));
    }

    @Test
    void depthWriteIsUnconditionalAndUsesTheComparedValue() throws IOException {
        String terrain = PeelShaderSource.wrap(read("/shaders/peel/terrain.fsh"));
        String model = read("/assets/lattice/shaders/core/lattice_main.fsh");
        for (String source : new String[]{terrain, model}) {
            int main = source.lastIndexOf("void main() {");
            int write = source.indexOf("gl_FragDepth = gl_FragCoord.z;", main);
            int branch = source.indexOf("if (", main);
            assertTrue(write > main && write < branch, "Depth must be assigned before any conditional/return");
        }
    }

    @Test
    void modelSamplesAlphaBeforeDivergentPeelDiscard() throws IOException {
        String source = read("/assets/lattice/shaders/core/lattice_main.fsh");
        int main = source.indexOf("void main() {");
        int albedo = source.indexOf("vec4 albedo = texture(Sampler0, texCoord);", main);
        int reject = source.indexOf("discard;", main);
        int peel = source.indexOf("if (ksg_PeelEnabled == 1)", main);
        int lighting = source.indexOf("vec3 normalTexture", main);
        assertTrue(albedo > main && albedo < reject,
                "Atlas alpha/parallax sampling must precede per-pixel rejection");
        assertTrue(peel > albedo && peel < lighting,
                "Reject hidden layers before expensive lighting, but after material sampling");
        assertFalse(source.contains("ksg_PeelEnabled == 6"));
        assertFalse(source.contains("ksg_PeelEnabled == 7"));
    }

    @Test
    void failsClosedForUnexpectedShaderEntryPoint() throws IOException {
        String source = read("/shaders/peel/terrain.fsh");
        assertThrows(IllegalArgumentException.class, () -> PeelShaderSource.wrap(source + source));
        assertThrows(IllegalArgumentException.class, () -> PeelShaderSource.wrap(source.substring(0, source.indexOf('{'))));
    }
}
