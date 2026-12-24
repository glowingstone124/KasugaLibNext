package cn.kycraft.lattice.rendering.models.mc.api.pbr;

/**
 * Immutable output settings consumed by Lattice's stylized PBR baker.
 *
 * @param smoothness       LabPBR perceptual smoothness, in [0, 1]
 * @param f0Code           LabPBR specular G byte: 0-229 dielectric, 230-254 predefined metal, 255 albedo metal
 * @param subsurface       subsurface-scattering strength, in [0, 1]
 * @param normalStrength   strength of normals derived from albedo luminance, in [0, 1]
 * @param emission         emission strength, in [0, 1]
 */
public record PbrConversionSettings(
        float smoothness,
        int f0Code,
        float subsurface,
        float normalStrength,
        float emission
) {
    /**
     * Constrains the four strengths to the unit interval and the specular code to one unsigned byte.
     * Floating-point strengths retain a supplied NaN.
     *
     * @param smoothness perceptual smoothness
     * @param f0Code LabPBR specular G code
     * @param subsurface subsurface-scattering strength
     * @param normalStrength strength of normals derived from albedo luminance
     * @param emission emission strength
     */
    public PbrConversionSettings {
        smoothness = Math.clamp(smoothness, 0.0f, 1.0f);
        f0Code = Math.clamp(f0Code, 0, 255);
        subsurface = Math.clamp(subsurface, 0.0f, 1.0f);
        normalStrength = Math.clamp(normalStrength, 0.0f, 1.0f);
        emission = Math.clamp(emission, 0.0f, 1.0f);
    }

    /**
     * Replaces the perceptual smoothness.
     *
     * @param value requested smoothness
     * @return new settings with only the smoothness replaced
     */
    public PbrConversionSettings withSmoothness(float value) {
        return new PbrConversionSettings(value, f0Code, subsurface, normalStrength, emission);
    }

    /**
     * Replaces the raw LabPBR specular G code, clamping it to 0 through 255.
     *
     * @param value dielectric or metal code
     * @return new settings with only the specular code replaced
     */
    public PbrConversionSettings withF0Code(int value) {
        return new PbrConversionSettings(smoothness, value, subsurface, normalStrength, emission);
    }

    /**
     * Encodes dielectric reflectance by rounding {@code value * 255} to the nearest integer
     * and clamping the result to the dielectric range, 0 through 229.
     *
     * @param value dielectric reflectance
     * @return new settings with the encoded dielectric value in the specular G channel
     */
    public PbrConversionSettings withDielectricF0(float value) {
        return withF0Code(Math.clamp(Math.round(value * 255.0f), 0, 229));
    }

    /**
     * Selects the preset's LabPBR metal code for the specular G channel.
     *
     * @param preset metal whose code to use
     * @return new settings with only the specular code replaced
     * @throws NullPointerException if the preset is null
     */
    public PbrConversionSettings withMetal(PbrMetalPreset preset) {
        return withF0Code(preset.f0Code());
    }

    /**
     * Replaces the strength of subsurface scattering.
     *
     * @param value requested subsurface-scattering strength
     * @return new settings with only the subsurface strength replaced
     */
    public PbrConversionSettings withSubsurface(float value) {
        return new PbrConversionSettings(smoothness, f0Code, value, normalStrength, emission);
    }

    /**
     * Replaces the strength used to derive normals from albedo luminance.
     *
     * @param value requested normal strength
     * @return new settings with only the normal strength replaced
     */
    public PbrConversionSettings withNormalStrength(float value) {
        return new PbrConversionSettings(smoothness, f0Code, subsurface, value, emission);
    }

    /**
     * Replaces the emission strength.
     *
     * @param value requested emission strength
     * @return new settings with only the emission replaced
     */
    public PbrConversionSettings withEmission(float value) {
        return new PbrConversionSettings(smoothness, f0Code, subsurface, normalStrength, value);
    }
}
