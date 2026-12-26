package cn.kycraft.lattice.scripting.resource;

import cn.kycraft.lattice.core.resource.identity.ResourceUri;
import cn.kycraft.lattice.core.resource.view.ResourceAccess;
import cn.kycraft.lattice.core.resource.view.ResourceQuery;
import cn.kycraft.lattice.scripting.ScriptEngine;
import cn.kycraft.lattice.scripting.discovery.ScriptThread;
import cn.kycraft.lattice.scripting.security.Api;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Data-only script surface. Java Path, streams and writable source backends cannot escape. */
public final class ScriptVfsFacade implements AutoCloseable {
    private final ResourceAccess access;
    private final @Nullable ScriptEngine engine;
    private final @Nullable ScriptSubmissionRing events;
    private final Map<String, ScriptResourceWorkspace> workspaces = new HashMap<>();

    /**
     * Creates a read-only facade without script-session workspace handles.
     *
     * @param access the resource access service
     */
    public ScriptVfsFacade(ResourceAccess access) { this(access, null, null); }

    /**
     * Creates a resource facade.
     *
     * @param access the resource access service
     * @param thread the owning script thread, or {@code null} without workspace events
     * @param engine the owning script engine, or {@code null} without workspace handles
     */
    public ScriptVfsFacade(ResourceAccess access, @Nullable ScriptThread thread, @Nullable ScriptEngine engine) {
        this.access = access;
        this.engine = engine;
        events = thread == null ? null : thread.createSubmissionRing("resources", 0, 256);
    }

    /**
     * Queries resources by logical path and type.
     *
     * @param prefix the logical path prefix
     * @param type the resource type filter
     * @param limit maximum number of results
     * @return serializable resource descriptors
     */
    @Api public List<Map<String, Object>> query(String prefix, String type, int limit) {
        ResourceQuery query = new ResourceQuery(prefix, type, "", Set.of(), Set.of(), Set.of(), true, 0, limit);
        return access.query(query).stream().map(d -> Map.<String, Object>of("uri", d.uri().toString(), "path", d.logicalPath(),
                "type", d.type(), "subtype", d.subtype(), "evidence", d.typeEvidence().name().toLowerCase(Locale.ROOT), "size", (double) d.size())).toList();
    }
    /**
     * Reads a resource as UTF-8 text.
     *
     * @param uri the resource URI
     * @param maximumBytes the maximum number of bytes to read
     * @return the resource text
     * @throws IOException if the resource cannot be read
     */
    @Api public String readText(String uri, int maximumBytes) throws IOException { return access.readText(ResourceUri.parse(uri), maximumBytes); }

    /**
     * Reads a resource and encodes it as Base64.
     *
     * @param uri the resource URI
     * @param maximumBytes the maximum number of bytes to read
     * @return the Base64-encoded resource data
     * @throws IOException if the resource cannot be read
     */
    @Api public String readBase64(String uri, int maximumBytes) throws IOException {
        return Base64.getEncoder().encodeToString(access.read(ResourceUri.parse(uri), maximumBytes));
    }

    /**
     * Writes UTF-8 text to a workspace file.
     *
     * @param workspace the workspace identifier
     * @param path the workspace file path
     * @param text the text to write
     * @throws IOException if the file cannot be written
     */
    @Api public void writeText(String workspace, String path, String text) throws IOException { access.writeText(workspace, path, text); }

    /**
     * Deletes a workspace path.
     *
     * @param workspace the workspace identifier
     * @param path the workspace path
     * @return whether a path was deleted
     * @throws IOException if the workspace cannot be modified
     */
    @Api public boolean delete(String workspace, String path) throws IOException { return access.delete(workspace, path); }

    /**
     * Lists available workspace identifiers.
     *
     * @return sorted workspace identifiers
     */
    @Api public List<String> workspaces() { return access.workspaceIds().stream().sorted().toList(); }

    /**
     * Opens a workspace handle for the current script session.
     *
     * @param id the workspace identifier
     * @return the workspace handle
     */
    @Api public ScriptResourceWorkspace workspace(String id) {
        if (engine == null || events == null) throw new IllegalStateException("Workspace handles require a script session");
        if (!access.workspaceIds().contains(id)) throw new SecurityException("PERMISSION_DENIED: workspace unavailable");
        return workspaces.computeIfAbsent(id, key -> new ScriptResourceWorkspace(access, key, engine, events));
    }

    /** Closes the resource access service and all workspace handles. */
    @Override public void close() {
        access.close();
        if (events != null) events.close();
        for (ScriptResourceWorkspace workspace : workspaces.values()) workspace.close();
        workspaces.clear();
    }
}
