package cn.kycraft.lattice.create.client;

import cn.kycraft.lattice.create.content.train.graph.RailwayLoadWarning;
import com.mojang.logging.LogUtils;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.toasts.SystemToast;
import net.minecraft.client.gui.screens.BackupConfirmScreen;
import net.minecraft.client.gui.screens.worldselection.EditWorldScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.level.storage.LevelStorageSource.LevelStorageAccess;

import java.io.IOException;

/** Holds the existing world-open operation until the player decides how to handle missing railway data. */
public final class RailwayWarningScreen {
    private RailwayWarningScreen() {}

    /**
     * Called by the client thread while the original world lock is held. Continue with that same
     * access on success, or release it before handing cancellation back to the world picker.
     */
    public static void check(LevelStorageAccess storage, Runnable resume, Runnable onFail) {
        var client = Minecraft.getInstance();
        var world = storage.getLevelPath(LevelResource.ROOT);
        Runnable cancel = () -> {
            storage.safeClose();
            onFail.run();
        };
        Util.ioPool().execute(() -> {
            try {
                var warning = RailwayLoadWarning.inspect(world);
                client.execute(() -> warning.ifPresentOrElse(
                        report -> confirm(storage, resume, cancel, "missing", report.count(), report.namespaces()),
                        resume));
            } catch (IOException | RuntimeException failure) {
                LogUtils.getLogger().warn("Could not check railway data in {}", world, failure);
                client.execute(() -> confirm(storage, resume, cancel, "check_failed"));
            }
        });
    }

    private static void confirm(LevelStorageAccess storage, Runnable resume, Runnable cancel,
                                String message, Object... args) {
        var key = "lattice.railway." + message;
        Minecraft.getInstance().setScreen(new BackupConfirmScreen(cancel, (backup, eraseCache) -> {
            if (backup && !backupWorld(storage)) return;
            resume.run();
        }, Component.translatable(key + ".title"), Component.translatable(key + ".details", args), false));
    }

    private static boolean backupWorld(LevelStorageAccess storage) {
        try {
            return EditWorldScreen.makeBackupAndShowToast(storage);
        } catch (RuntimeException failure) {
            // LevelStorageAccess wraps failures creating the backup directory in RuntimeException.
            if (!(failure.getCause() instanceof IOException cause)) throw failure;
            LogUtils.getLogger().warn("Failed to create the backup directory", cause);
            Minecraft.getInstance().getToasts().addToast(new SystemToast(SystemToast.SystemToastId.WORLD_BACKUP,
                    Component.translatable("selectWorld.edit.backupFailed"), Component.literal(cause.toString())));
            return false;
        }
    }
}
