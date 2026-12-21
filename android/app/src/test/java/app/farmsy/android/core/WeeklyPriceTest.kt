package app.farmsy.android.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.text.NumberFormat
import java.util.Currency
import java.util.Locale

/// The paywall shows the yearly price per week. It must round down, so the
/// weekly figure times 52 never comes to more than the price actually charged.
class WeeklyPriceTest {
    private fun fmt(amount: Double, currency: String, locale: Locale): String =
        NumberFormat.getCurrencyInstance(locale).apply {
            this.currency = Currency.getInstance(currency); minimumFractionDigits = 2; maximumFractionDigits = 2
        }.format(amount)

    @Test fun dutchEuro() {
        val nl = Locale.forLanguageTag("nl-NL")
        assertEquals(fmt(0.38, "EUR", nl), PurchaseStore.weeklyPrice(19_990_000, "EUR", nl))
    }

    @Test fun roundsDownNeverUp() {
        // 29.99 / 52 = 0.5767
        assertEquals("$0.57", PurchaseStore.weeklyPrice(29_990_000, "USD", Locale.US))
    }

    @Test fun exactStaysExact() {
        assertEquals("$1.00", PurchaseStore.weeklyPrice(52_000_000, "USD", Locale.US))
    }

    @Test fun noPriceNoClaim() {
        assertNull(PurchaseStore.weeklyPrice(0, "USD", Locale.US))
    }

    @Test fun noTrialIdIsNotTheYearly() {
        assertTrue(PurchaseStore.isProduct("farmsy_membership_yearly:yearly", PurchaseStore.YEARLY_PRODUCT_ID))
        assertFalse(PurchaseStore.isProduct("farmsy_membership_yearly_notrial:yearly", PurchaseStore.YEARLY_PRODUCT_ID))
        assertTrue(PurchaseStore.isProduct("farmsy_membership_yearly_notrial:yearly", PurchaseStore.YEARLY_NO_TRIAL_PRODUCT_ID))
    }
}
