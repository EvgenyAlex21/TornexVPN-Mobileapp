package app.tornex.vpn

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NetworkProfileFilterTest {
    @Test fun wifiTaggedProfilesAreVisibleOnlyOnWifiWhenFilteringIsEnabled() {
        assertTrue(matchesCurrentNetworkProfile("NL Amsterdam [WIFI]", "wifi"))
        assertFalse(matchesCurrentNetworkProfile("NL Amsterdam [WIFI]", "mobile"))
    }

    @Test fun mobileTaggedProfilesAreVisibleOnMobileNetworks() {
        assertTrue(matchesCurrentNetworkProfile("DE Frankfurt LTE", "mobile"))
        assertTrue(matchesCurrentNetworkProfile("DE Frankfurt MOBILE", "mobile"))
        assertFalse(matchesCurrentNetworkProfile("DE Frankfurt LTE", "wifi"))
    }

    @Test fun untaggedProfilesAndUnknownNetworkRemainVisible() {
        assertTrue(matchesCurrentNetworkProfile("Default server", "wifi"))
        assertTrue(matchesCurrentNetworkProfile("Default server", "mobile"))
        assertTrue(matchesCurrentNetworkProfile("NL [WIFI]", "other"))
    }
}
