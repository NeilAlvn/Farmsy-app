package app.farmsy.android.core

import android.content.Context
import app.farmsy.android.BuildConfig
import com.posthog.android.PostHogAndroid
import com.posthog.android.PostHogAndroidConfig
import com.posthog.PostHog
import io.sentry.android.core.SentryAndroid
import io.sentry.Sentry

/// Crash reporting (Sentry) + product analytics (PostHog) — mirrors iOS
/// Observability.
///
/// Both are keyed from the gitignored secrets.properties and are **no-ops when
/// their key is absent**, so debug builds behave normally.
///
/// PostHog note: the app shares the *same* project key as the website and calls
/// `identify` with the Supabase user id — the same id passed to
/// `Purchases.logIn`. One project + one id means a web signup who later opens the
/// app is a single user, not two fragments.
object Observability {

    fun start(context: Context) {
        if (Backend.SENTRY_DSN.isNotEmpty()) {
            SentryAndroid.init(context) { options ->
                options.dsn = Backend.SENTRY_DSN
                options.isSendDefaultPii = false          // no emails/IPs — matches web
                options.tracesSampleRate = 0.2
                options.environment = if (BuildConfig.DEBUG) "debug" else "production"
                options.isEnabled = !BuildConfig.DEBUG     // don't report from dev
            }
        }
        if (Backend.POSTHOG_KEY.isNotEmpty()) {
            val config = PostHogAndroidConfig(
                projectToken = Backend.POSTHOG_KEY,
                host = Backend.POSTHOG_HOST,
            ).apply {
                // Automatic screen capture OFF — it names screens after their class and
                // buries the thirteen events we name deliberately (and PostHog bills on
                // volume). Lifecycle events (Application Opened / Backgrounded / Installed)
                // stay on, matching iOS.
                captureScreenViews = false
                // `$rageclick` for Compose and Views (SDK 3.68+), named by the
                // `screen(...)` calls below. Taps only, never text.
                captureRageClicks = true
                // 3.x after 3.11 also registers the FCM token with PostHog and
                // captures notification opens by default. Push runs through our
                // own backend; keep the device token out of the analytics tool.
                capturePushNotificationSubscriptions = false
                capturePushNotificationOpened = false
            }
            PostHogAndroid.setup(context, config)
        }
    }

    /// A readable `$screen` event ("map", "farm_detail", "onboarding_welcome").
    /// Call it with whatever is frontmost, including when a sheet closes.
    fun screen(name: String) {
        if (Backend.POSTHOG_KEY.isNotEmpty()) PostHog.screen(name)
    }

    /// Tie analytics + crash reports to the signed-in user (Supabase id).
    fun identify(userId: String) {
        if (Backend.POSTHOG_KEY.isNotEmpty()) PostHog.identify(userId)
        if (Backend.SENTRY_DSN.isNotEmpty()) {
            Sentry.configureScope { scope ->
                scope.user = io.sentry.protocol.User().apply { id = userId }
            }
        }
    }

    /// On sign-out, stop attributing events to the previous user.
    fun reset() {
        if (Backend.POSTHOG_KEY.isNotEmpty()) PostHog.reset()
        if (Backend.SENTRY_DSN.isNotEmpty()) Sentry.configureScope { it.user = null }
    }

    /// Answers "is this person a member right now?" for the `is_member` property.
    /// Read at fire time, never cached at launch, so someone who buys mid-session
    /// flips on their next event. SessionStore installs the real answer.
    var isMemberProvider: () -> Boolean = { false }

    /// Fire-and-forget product event. The name has to be an `AnalyticsEvent` —
    /// there is no string overload, so a typo cannot create a new event — and
    /// every event carries `is_member`, `platform` and `app_version`.
    fun capture(event: AnalyticsEvent, props: Map<String, Any> = emptyMap()) {
        if (Backend.POSTHOG_KEY.isEmpty()) return
        val all = HashMap<String, Any>(props)
        all[AnalyticsProp.IS_MEMBER] = isMemberProvider()
        all[AnalyticsProp.PLATFORM] = "android"
        all[AnalyticsProp.APP_VERSION] = BuildConfig.VERSION_NAME
        PostHog.capture(event.key, properties = all)
    }
}
