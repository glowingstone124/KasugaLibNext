package cn.kycraft.lattice.rendering.models.mc.backend;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Wraps Sodium's terrain fragment entry point for depth peeling. */
public final class PeelShaderSource {
    private static final String WRAPPER = loadWrapper();
    private static final Pattern COMMENTS = Pattern.compile("//[^\\r\\n]*|/\\*[\\s\\S]*?\\*/");
    private static final Pattern ENTRY = Pattern.compile("\\bvoid\\s+(main)\\s*\\(\\s*(?:void\\s*)?\\)\\s*\\{");

    private PeelShaderSource() {}

    /**
     * Adds the peel pass at the original entry point, preserving the surrounding declarations.
     *
     * @param source Sodium terrain fragment source with a single main definition and fragColor output
     * @return wrapped source, or the original source if already wrapped
     * @throws IllegalArgumentException if the entry point is missing or ambiguous
     */
    public static String wrap(String source) {
        // Mask comments without moving offsets so the original text (including line directives) survives.
        String code = COMMENTS.matcher(source).replaceAll(match -> " ".repeat(match.end() - match.start()));
        if (code.contains("ksg_PeelEnabled")) return source;
        Matcher entry = ENTRY.matcher(code);
        if (!entry.find()) throw new IllegalArgumentException("Cannot find Sodium fragment entry point");
        int start = entry.start();
        int name = entry.start(1);
        int end = entry.end(1);
        if (entry.find()) throw new IllegalArgumentException("Multiple Sodium fragment entry points");

        // Later passes can declare helpers before main and call them inside the original body.
        // A forward declaration keeps that order, while return still resumes the peel epilogue.
        return source.substring(0, start) + WRAPPER + source.substring(start, name)
                + "ksg_original_main" + source.substring(end);
    }

    private static String loadWrapper() {
        String path = "/assets/lattice/shaders/core/lattice_peel_terrain.glsl";
        try (InputStream resource = PeelShaderSource.class.getResourceAsStream(path)) {
            if (resource == null) throw new IllegalStateException("Missing shader: " + path);
            return new String(resource.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException failure) {
            throw new IllegalStateException("Cannot read shader: " + path, failure);
        }
    }
}
