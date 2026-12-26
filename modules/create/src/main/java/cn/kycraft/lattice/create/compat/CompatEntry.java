package cn.kycraft.lattice.create.compat;

import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.NeoForgeMod;

public class CompatEntry {

    public static boolean aeronauticsEnabled() {
        return ModList.get().isLoaded("aeronautics_bundled");
    }

    public static boolean simrailEnabled() {
        return ModList.get().isLoaded("simurail");
    }

    public static boolean loconauticsEnabled() {
        return ModList.get().isLoaded("loconautics");
    }
}
