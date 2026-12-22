package cn.kycraft.lattice.rendering.models.uml.dynamic.fsm;

import java.util.Arrays;
import java.util.Set;

/**
 * Selects which bone channels a layer can influence.
 * Wildcard masks match every bone. Explicit masks match case-sensitive names from an unmodifiable snapshot.
 *
 * @param names the explicit names for exact matching, with {@code null} treated as an empty set
 * @param wildcard whether every bone matches
 */
public record BoneMask(Set<String> names, boolean wildcard) {

    /**
     * Creates a wildcard mask that matches every bone.
     *
     * @return a wildcard mask with an empty explicit name set
     */
    public static BoneMask all() {
        return new BoneMask(Set.of(), true);
    }

    /**
     * Creates an explicit mask from the supplied names as written.
     * An empty argument list selects no bones.
     *
     * @param names the distinct bone names to match exactly
     * @return an explicit mask containing those names
     * @throws NullPointerException if the array or any name is null
     * @throws IllegalArgumentException if a name is supplied more than once
     */
    public static BoneMask only(String... names) {
        return new BoneMask(Set.of(names), false);
    }

    /**
     * Parses a wildcard or a comma-separated list of literal bone names.
     * A null or blank value, or exactly {@code *}, selects all bones. Other values are split at commas;
     * each name is {@linkplain String#trim() trimmed}, empty names are dropped and duplicates coalesce.
     *
     * @param value the wildcard or comma-separated list
     * @return the wildcard mask or the parsed explicit mask
     */
    public static BoneMask of(String value) {
        if (value == null || value.isBlank() || value.equals("*")) {
            return all();
        }
        return new BoneMask(Arrays.stream(value.split(",")).map(String::trim).filter(s -> !s.isEmpty()).collect(java.util.stream.Collectors.toSet()), false);
    }

    /**
     * Creates a mask with an unmodifiable snapshot of the names.
     *
     * @param names the explicit names to copy, or {@code null} for an empty set
     * @param wildcard whether to match every bone
     * @throws NullPointerException if the supplied set contains a null name
     */
    public BoneMask {
        names = names == null ? Set.of() : Set.copyOf(names);
    }

    /**
     * Tests a bone name using this mask's wildcard flag or explicit name set.
     *
     * @param bone the bone name to test
     * @return whether the wildcard is enabled or the exact name is present
     */
    public boolean matches(String bone) {
        return wildcard || names.contains(bone);
    }
}
