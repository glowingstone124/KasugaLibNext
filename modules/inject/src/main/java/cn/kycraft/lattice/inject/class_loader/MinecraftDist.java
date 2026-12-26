package cn.kycraft.lattice.inject.class_loader;

import io.micronaut.context.condition.Condition;
import io.micronaut.context.condition.ConditionContext;
import net.neoforged.fml.ModList;

/** Micronaut conditions for the current Minecraft distribution and loaded mods. */
public interface MinecraftDist {
    /** Enables a bean on the client distribution. */
    public static class IsClient implements Condition {
        /** Creates the client condition. */
        public IsClient() {}

        @Override
        public boolean matches(ConditionContext context) {
            return Envs.isClient();
        }
    }

    /** Enables a bean on a dedicated server distribution. */
    public static class IsDedicatedServer implements Condition {
        /** Creates the dedicated-server condition. */
        public IsDedicatedServer() {}

        @Override
        public boolean matches(ConditionContext context) {
            return Envs.isDedicatedServer();
        }
    }

    /** Enables a bean in a development environment. */
    public static class IsDevelopment implements Condition {
        /** Creates the development condition. */
        public IsDevelopment() {}

        @Override
        public boolean matches(ConditionContext context) {
            return Envs.isDevEnvironment();
        }
    }

    /** Condition that never matches. */
    public class Never implements Condition {
        /** Creates a never-matching condition. */
        public Never() {}

        @Override
        public boolean matches(ConditionContext context) {
            return false;
        }
    }

    /** Enables a bean when a named mod is loaded. */
    public abstract class ModLoaded implements Condition {
        /** Creates a mod-loaded condition. */
        public ModLoaded() {}

        /** Checks whether the requested mod is loaded. */
        @Override
        public boolean matches(ConditionContext context) {
            return ModList.get().isLoaded(getModId());
        }

        /**
         * Returns the mod identifier to test.
         *
         * @return loaded mod identifier
         */
        public abstract String getModId();
    }
}
