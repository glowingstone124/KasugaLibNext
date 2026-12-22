package cn.kycraft.lattice.rendering.models.mc.component;

import cn.kycraft.lattice.rendering.models.mc.preview.LivePreviewIndex;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LiveModelSyncLogoutTest {
    @AfterEach
    void cleanup() {
        LiveModelSync.clearPendingMessages();
        LivePreviewIndex.clear();
    }

    @Test
    void logoutWhileSyncingUsesNeutralNoticeAndClearsPendingMessages() {
        LiveModelSync.queuePendingMessage("自动重载失败，请修正模型后重新保存");
        LiveModelSync.queuePendingMessage(LiveModelSync.MULTIPLAYER_STOP_MESSAGE);

        String notice = LiveModelSync.handleLogout(true);

        assertEquals(LiveModelSync.LOGOUT_STOP_MESSAGE, notice);
        assertFalse(notice.contains("多人"), "singleplayer logout must not report the multiplayer gate");
        assertTrue(LiveModelSync.pendingMessagesSnapshot().isEmpty(),
                "messages queued for the previous world must not leak into the next login");
    }

    @Test
    void logoutWithoutActiveSyncStillDropsPendingMessages() {
        LiveModelSync.queuePendingMessage("stale message");

        assertNull(LiveModelSync.handleLogout(false));
        assertTrue(LiveModelSync.pendingMessagesSnapshot().isEmpty());
    }

    @Test
    void logoutEventClearsPendingQueueEvenWithoutPlayer() {
        LiveModelSync.queuePendingMessage("stale message");
        LivePreviewIndex.update(java.util.List.of("lattice_live:models/dfh2_cab.bbmodel"));
        assertFalse(LivePreviewIndex.projectNames().isEmpty());

        LiveModelSync.onLoggedOut(null);

        assertTrue(LiveModelSync.pendingMessagesSnapshot().isEmpty());
        assertTrue(LivePreviewIndex.projectNames().isEmpty());
    }

    @Test
    void loginOutsideLocalSingleplayerUsesMultiplayerNotice() {
        assertNull(LiveModelSync.loginStopMessage(true, true));
        assertNull(LiveModelSync.loginStopMessage(false, false));
        assertEquals(LiveModelSync.MULTIPLAYER_STOP_MESSAGE,
                LiveModelSync.loginStopMessage(true, false));
        assertTrue(LiveModelSync.MULTIPLAYER_STOP_MESSAGE.contains("多人模式"));
    }

    @Test
    void pendingQueueDeduplicatesAndCapsEntries() {
        for (int index = 0; index < 20; index++) {
            LiveModelSync.queuePendingMessage("message-" + index);
        }
        LiveModelSync.queuePendingMessage("message-19");

        var pending = LiveModelSync.pendingMessagesSnapshot();
        assertEquals(16, pending.size());
        assertEquals("message-4", pending.getFirst());
        assertEquals("message-19", pending.getLast());
    }
}
