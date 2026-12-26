package cn.kycraft.lattice.scripting.discovery;

import jakarta.annotation.Nullable;

import java.util.List;

/**
 * Holds manifest metadata for a script package. Direct construction retains the supplied workspace list and entry configuration; the discovery scanner provides normalized string lists.
 *
 * @param name declared name, or null for an anonymous package
 * @param engine requested engine name, or null when omitted
 * @param description package description, if supplied
 * @param version declared version, if supplied
 * @param main declared main script path, if supplied
 * @param workspaces workspace declarations in discovery order
 * @param entry entry script paths grouped by side or registration phase
 */
public record PackageInfo(
        @Nullable String name,
        @Nullable String engine,
        @Nullable String description,
        @Nullable String version,
        @Nullable String main,
        List<String> workspaces,
        EntryConfig entry
) {
    /**
     * Groups phase- and side-specific script paths. The record retains the supplied lists in their given order.
     *
     * @param server server-side entry script paths
     * @param client client-side entry script paths
     * @param common entry script paths shared by server and client
     * @param register entry script paths for data-driven content registration
     */
    public record EntryConfig(
            List<String> server,
            List<String> client,
            List<String> common,
            List<String> register
    ) {
        /**
         * Creates an entry configuration without registration scripts.
         *
         * @param server server-side entry script paths
         * @param client client-side entry script paths
         * @param common entry script paths shared by both sides
         */
        public EntryConfig(List<String> server, List<String> client, List<String> common) {
            this(server, client, common, List.of());
        }
    }
}
