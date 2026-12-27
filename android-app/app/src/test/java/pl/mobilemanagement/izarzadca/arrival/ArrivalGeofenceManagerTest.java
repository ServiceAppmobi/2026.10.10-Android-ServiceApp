package pl.mobilemanagement.izarzadca.arrival;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;

public class ArrivalGeofenceManagerTest {
    @Test
    public void authorizationHeaderAddsExactlyOneBearerPrefix() {
        assertEquals("Bearer abc123", ArrivalGeofenceManager.authorizationHeader("abc123"));
        assertEquals("Bearer abc123", ArrivalGeofenceManager.authorizationHeader("Bearer abc123"));
        assertEquals("Bearer abc123", ArrivalGeofenceManager.authorizationHeader("bearer Bearer abc123"));
    }

    @Test
    public void authorizationHeaderRejectsMissingToken() {
        assertNull(ArrivalGeofenceManager.authorizationHeader(null));
        assertNull(ArrivalGeofenceManager.authorizationHeader("  "));
    }

    @Test
    public void arrivalTrackingStaysDisabledUntilBackendDeploymentIsVerified() {
        assertFalse(ArrivalGeofenceManager.isArrivalApiAvailable());
    }
}
