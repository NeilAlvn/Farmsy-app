package app.farmsy.android.core

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.location.Location
import app.farmsy.android.R
import java.time.DayOfWeek
import java.time.ZonedDateTime
import java.time.temporal.TemporalAdjusters

/// "In season now": one local notification on Saturday at 09:30, when farm
/// shops get their visits, about a product that just came into season. A tap
/// opens the Season tab. The Android twin of iOS `SeasonNotice`.
///
/// No server: every time the app goes to the background it reads the season
/// feed and re-arms the one alarm, so there is never more than one pending and
/// Saturday fires it at most once a week. A product is only announced once
/// (remembered for 12 notifications); when the feed has nothing new, nothing
/// is armed. Inexact alarm and re-armed on app start, as `TrialReminder`.
///
/// ponytail: only the next Saturday is armed, so someone who never opens the
/// app again gets one notification, not one a week. Arm a few weeks ahead from
/// the season calendar if lapsed users turn out to need more nudges.
object SeasonNotice {
    /// The Profile switch, in the "farmsy" prefs. Missing means on.
    const val KEY_ON = "seasonNotifications"
    private const val PREFS = "farmsy"
    private const val KEY_PENDING = "seasonNoticePending"       // "<slug>|<unix fire time>"
    private const val KEY_ANNOUNCED = "seasonNoticeAnnounced"   // slugs already sent, oldest first, comma-separated
    private const val KEY_TITLE = "seasonNoticeTitle"
    private const val KEY_BODY = "seasonNoticeBody"
    private const val MEMORY = 12

    /** [count]: farms within the search radius that list it; null when unknown. */
    data class Pick(val slug: String, val name: String, val count: Int?)

    /// What to announce: the week's hero, else the first product that just
    /// arrived, skipping all-year products, anything already announced, and
    /// anything no farm near you sells (an unknown count still goes).
    fun pick(feed: SeasonFeed, announced: Set<String>, language: String, nearby: (SeasonalItem) -> Int?): Pick? {
        val candidates = (listOfNotNull(feed.hero?.item) + feed.arriving)
            .distinctBy { it.slug }
            .filter { it.months.size < 12 && it.slug !in announced }
        for (item in candidates) {
            val n = nearby(item)
            if (n != 0) return Pick(item.slug, item.label(language), n)
        }
        return null
    }

    /// The next Saturday 09:30 strictly after [now], in its zone.
    fun nextFire(now: ZonedDateTime): ZonedDateTime {
        val t = now.with(TemporalAdjusters.nextOrSame(DayOfWeek.SATURDAY)).withHour(9).withMinute(30).withSecond(0).withNano(0)
        return if (t.isAfter(now)) t else t.plusWeeks(1)
    }

    /// The announced list once an armed notification whose time has passed is
    /// counted as sent. Null when nothing changed.
    fun settle(announced: List<String>, pending: String?, nowSeconds: Long): List<String>? {
        val slug = pending?.substringBeforeLast('|', "")?.takeIf { it.isNotEmpty() } ?: return null
        val at = pending.substringAfterLast('|').toLongOrNull() ?: return null
        if (at > nowSeconds) return null
        return (announced + slug).takeLast(MEMORY)
    }

    suspend fun refresh(ctx: Context, farms: FarmsStore, location: Location?) {
        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val announced = prefs.getString(KEY_ANNOUNCED, "").orEmpty().split(',').filter { it.isNotEmpty() }
        settle(announced, prefs.getString(KEY_PENDING, null), System.currentTimeMillis() / 1000)?.let {
            prefs.edit().putString(KEY_ANNOUNCED, it.joinToString(",")).remove(KEY_PENDING).apply()
        }
        if (!prefs.getBoolean(KEY_ON, true) || !PushRegistrar.notificationsAllowed(ctx)) return cancel(ctx)
        SeasonFeedStore.load()
        val feed = SeasonFeedStore.feed.value ?: return   // offline: keep what is armed
        farms.loadFlagsIfNeeded()
        val done = prefs.getString(KEY_ANNOUNCED, "").orEmpty().split(',').toSet()
        val pick = pick(feed, done, ShoppingItems.language(ctx)) { item ->
            if (location == null || !farms.flagsLoaded.value) null
            else FarmsStore.productsNearby(
                listOf(ShoppingItem(item.slug, item.nl, item.en, item.terms)), farms.pins.value, farms.produceByOsm,
                location.latitude, location.longitude, SearchRadius.km.value,
            ).firstOrNull()?.count ?: 0
        } ?: return cancel(ctx)

        val at = nextFire(ZonedDateTime.now()).toEpochSecond()
        val body = when (val n = pick.count) {
            null -> ctx.getString(R.string.season_notice_body)
            1 -> ctx.getString(R.string.season_notice_body_one)
            else -> ctx.getString(R.string.season_notice_body_arg, n)
        }
        val stamp = "${pick.slug}|$at"
        val isNew = prefs.getString(KEY_PENDING, null) != stamp
        prefs.edit().putString(KEY_PENDING, stamp)
            .putString(KEY_TITLE, ctx.getString(R.string.season_notice_title_arg, pick.name))
            .putString(KEY_BODY, body).apply()
        arm(ctx, at * 1000)
        if (isNew) Observability.capture(AnalyticsEvent.SEASON_NOTIFICATION_SCHEDULED, mapOf(AnalyticsProp.PRODUCT to pick.slug))
    }

    /// The Profile switch. Off cancels the armed one now; on arms at the next background.
    fun setEnabled(ctx: Context, on: Boolean) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_ON, on).apply()
        if (!on) cancel(ctx)
    }

    fun isEnabled(ctx: Context): Boolean = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_ON, true)

    /// From `FarmsyApp.onCreate`: put back an alarm a reboot cleared.
    fun rearm(ctx: Context) {
        val at = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_PENDING, null)
            ?.substringAfterLast('|')?.toLongOrNull() ?: return
        if (at * 1000 > System.currentTimeMillis()) arm(ctx, at * 1000)
    }

    private fun cancel(ctx: Context) {
        ctx.getSystemService(AlarmManager::class.java).cancel(pending(ctx))
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(KEY_PENDING).apply()
    }

    private fun arm(ctx: Context, atMillis: Long) {
        ctx.getSystemService(AlarmManager::class.java).set(AlarmManager.RTC_WAKEUP, atMillis, pending(ctx))
    }

    private fun pending(ctx: Context): PendingIntent = PendingIntent.getBroadcast(
        ctx, 1, Intent(ctx, SeasonNoticeReceiver::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    /// Keeps the pending stamp: the next refresh sees its time has passed and
    /// counts the product as announced.
    internal fun fire(ctx: Context) {
        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (!prefs.getBoolean(KEY_ON, true)) return
        val slug = prefs.getString(KEY_PENDING, null)?.substringBeforeLast('|') ?: return
        PushRegistrar.show(ctx, prefs.getString(KEY_TITLE, null), prefs.getString(KEY_BODY, null), null, season = slug)
    }
}

/// Declared in the manifest; the alarm above wakes it.
class SeasonNoticeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = SeasonNotice.fire(context)
}
