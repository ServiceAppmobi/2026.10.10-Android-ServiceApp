package pl.mobilemanagement.izarzadca.common.notification.api;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class NotificationRegisterServiceTest {

    @Test
    public void logoutBlocksActivityRecreationWithSameAuthenticatedSession() {
        assertTrue(NotificationRegisterService.shouldBlockAuthenticatedSession(
                true, "same-session-fingerprint", "same-session-fingerprint"));
    }

    @Test
    public void newAuthenticatedSessionCanResumeAfterLegacyLogoutMarkerWithoutFingerprint() {
        assertFalse(NotificationRegisterService.shouldBlockAuthenticatedSession(
                true, null, "new-session-fingerprint"));
    }

    @Test
    public void differentAuthenticatedSessionCanResumeAfterLogout() {
        assertFalse(NotificationRegisterService.shouldBlockAuthenticatedSession(
                true, "old-session-fingerprint", "new-session-fingerprint"));
    }

    @Test
    public void ordinarySessionIsNotBlockedWhenLogoutIsNotPending() {
        assertFalse(NotificationRegisterService.shouldBlockAuthenticatedSession(
                false, "same-session-fingerprint", "same-session-fingerprint"));
    }
}
