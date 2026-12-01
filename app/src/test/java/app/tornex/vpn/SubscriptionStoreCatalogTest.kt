package app.tornex.vpn

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URI

class SubscriptionStoreCatalogTest {
    @Test
    fun allInstallableFeedsUseUniqueHttpsUrls() {
        val sources = SubscriptionStoreCatalog.freeProfiles.flatMap { it.sources }
        assertTrue("Каталог должен содержать хотя бы один Raw-фид", sources.isNotEmpty())
        sources.forEach { source ->
            val uri = URI(source.url)
            assertEquals("https", uri.scheme.lowercase())
            assertNotNull(uri.host)
            assertTrue(uri.host.isNotBlank())
            assertFalse(source.url.contains(" "))
        }
        assertEquals("Raw-ссылки не должны повторяться", sources.size, sources.map { it.url }.distinct().size)
    }

    @Test
    fun ownersAndRepositoriesAreLinked() {
        SubscriptionStoreCatalog.freeProfiles.forEach { profile ->
            assertEquals("https://github.com/${profile.handle}", profile.profileUrl)
            assertEquals("https://github.com/${profile.repository}", profile.repositoryUrl)
            assertTrue(profile.sources.isNotEmpty() || !profile.informationOnly.isNullOrBlank())
        }
    }

    @Test
    fun knownOversizedOrNonServerSourcesAreNotMarkedInstallable() {
        val all = SubscriptionStoreCatalog.freeProfiles.flatMap { it.sources }
        assertNotNull(all.first { it.title == "BLACK · VLESS" }.unavailableReason)
        assertNotNull(all.first { it.title == "WHITE · CIDR (checked)" }.unavailableReason)
        assertNotNull(all.first { it.title == "All alive servers" }.unavailableReason)
        assertNotNull(all.first { it.title == "Bypass · часть 6" }.unavailableReason)
        assertNotNull(all.first { it.title == "Список №4" }.unavailableReason)
        assertTrue(all.first { it.title == "Raw collection · bypass-all" }.unavailableReason == null)
        assertTrue(all.first { it.title == "Bypass · полный список" }.unavailableReason == null)
        assertFalse(SubscriptionStoreCatalog.freeProfiles.any { it.repository == "NullCoreDeveloper/v2whitelist" })
        assertFalse(SubscriptionStoreCatalog.freeProfiles.any { it.repository == "igareck/anti-dpi-for-russia" })
    }

    @Test
    fun myAppVpnCountryFeedsMatchPublishedCountryCatalog() {
        val myAppVpn = SubscriptionStoreCatalog.freeProfiles.single { it.repository == "indelingDanil/MyAppVPN-subs" }
        val countries = myAppVpn.sources.mapNotNull { source ->
            Regex("/by-country/([A-Z]{2})\\.txt$").find(source.url)?.groupValues?.get(1)
        }.toSet()
        assertTrue("Должны присутствовать опубликованные country feeds", countries.containsAll(setOf("AE", "AM", "DE", "DK", "GE", "NL", "US", "VN")))
        assertEquals("Каталог должен отражать все 49 стран из meta.json на 01.12.2026", 49, countries.size)
        assertTrue("UA отсутствует в текущем meta.json", "UA" !in countries)
    }

    @Test
    fun paidOffersContainTheFourRequestedTelegramDestinations() {
        val urls = SubscriptionStoreCatalog.paidOffers.map { it.url }
        assertEquals(4, urls.size)
        assertTrue(urls.all { it.startsWith("https://t.me/") || it.startsWith("https://telegram.me/") })
        assertTrue(urls.any { it.contains("VPNDendibot") })
        assertTrue(urls.any { it.contains("QuattroVPN_BOT") })
        assertTrue(urls.any { it.contains("DureVpnBot") })
        assertTrue(urls.any { it.contains("+I50SbCORLKU1YmEy") })
    }
}
