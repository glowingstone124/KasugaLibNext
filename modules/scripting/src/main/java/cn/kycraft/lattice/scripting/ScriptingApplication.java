package cn.kycraft.lattice.scripting;

import io.micronaut.context.annotation.Context;
import jakarta.annotation.PostConstruct;
import jakarta.inject.Inject;
import cn.kycraft.lattice.core.resource.ResourceSystem;
import cn.kycraft.lattice.core.resource.ScopedResourceManager;
import cn.kycraft.lattice.core.resource.ScopedResourceManagerConsumer;
import cn.kycraft.lattice.core.resource.ServerResourceReloadFinishEvent;
import cn.kycraft.lattice.scripting.discovery.PackageSystem;
import net.minecraft.server.MinecraftServer;
import org.jetbrains.annotations.Nullable;

import java.util.Set;

/** Connects the scripting system to the shared resource system. */
@Context()
public class ScriptingApplication {
    @Inject()
    ResourceSystem system;
    @Inject()
    ScriptingSystem scriptingSystem;

    /** Creates the scripting application bean. */
    public ScriptingApplication() {
    }

    /** Registers the scripting system as a resource consumer. */
    @PostConstruct
    public void init() {
        system.registerConsumer(scriptingSystem);
    }
}
