package app.farmsy.android.features.map

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.semantics
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.ui.platform.LocalUriHandler
import app.farmsy.android.core.PushRegistrar
import app.farmsy.android.features.auth.AuthSheetMode
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.farmsy.android.LocalPurchases
import app.farmsy.android.LocalRequestAuth
import app.farmsy.android.LocalSession
import app.farmsy.android.R
import app.farmsy.android.core.AnalyticsEvent
import app.farmsy.android.core.AnalyticsProp
import app.farmsy.android.core.AnalyticsValue
import app.farmsy.android.core.Observability
import app.farmsy.android.ui.theme.FarmsyColors
import app.farmsy.android.ui.theme.FitText
import app.farmsy.android.ui.theme.Haptics
import app.farmsy.android.ui.theme.display
import app.farmsy.android.ui.theme.geist
import com.revenuecat.purchases.Package
import kotlinx.coroutines.launch

enum class PendingBuyOutcome { ALREADY_MEMBER, PROCEED, ABANDON }

/// What a pending buy does once sign-in completes — the Android twin of iOS
/// `ProUpsellSheet.pendingBuyOutcome`. One place, so the rule can be tested
/// without a store or a session: never charge an existing member, and never
/// charge on a profile we could not read. `hasFullAccess` is false for a profile
/// that never loaded, which is exactly why the loaded flag is a separate argument.
fun pendingBuyOutcome(profileLoaded: Boolean, hasFullAccess: Boolean): PendingBuyOutcome = when {
    !profileLoaded -> PendingBuyOutcome.ABANDON
    hasFullAccess -> PendingBuyOutcome.ALREADY_MEMBER
    else -> PendingBuyOutcome.PROCEED
}

/// The one Plus sheet — the Android twin of iOS `ProUpsellSheet`, presented
/// everywhere via `LocalShell.current.openPlus` and from a locked recipe. Sells
/// recipes only (owner, 2026-12-14: map, routes, alerts and live availability are
/// free). Calm on purpose, like Nime's paywall: a recipe photo, three lines, two
/// plans, one button. Buys through the native Play flow (`purchases.purchase`).
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProUpsellSheet(trigger: AnalyticsValue.Trigger? = null, onDismiss: () -> Unit) {
    val session = LocalSession.current
    val purchases = LocalPurchases.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val requestAuth = LocalRequestAuth.current
    val haptics = LocalHapticFeedback.current
    val uriHandler = LocalUriHandler.current
    // `source` on the paywall events: where the sheet was opened from.
    val source = trigger?.key ?: "unknown"
    // Asked right after a trial starts, for the trial-ending reminder.
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    val currentSession by session.session.collectAsState()
    val userId = currentSession?.user?.id
    // The tap that was waiting for sign-in; consumed when the session appears.
    // The one tap that was waiting for sign-in: a package to buy, or a restore.
    // One value, so a plan tap followed by a restore tap cannot start both.
    var pendingPkg by remember { mutableStateOf<Package?>(null) }
    var pendingRestore by remember { mutableStateOf(false) }

    val isPurchasing by purchases.isPurchasing.collectAsState()
    val purchaseError by purchases.purchaseError.collectAsState()
    val yearlyPkg by purchases.yearly.collectAsState()
    val lifetimePkg by purchases.lifetime.collectAsState()
    val noTrialPkg by purchases.yearlyNoTrial.collectAsState()
    val didLoadOffering by purchases.didLoadOffering.collectAsState()
    var isChecking by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { purchases.loadOffering() }

    // The one place `paywall_viewed` is captured. Call sites used to capture it
    // themselves, which reported a paywall for signed-out taps that actually got
    // the sign-in sheet, and reported nothing at all for the entry points that
    // never had a capture. This effect runs once per presentation, so one shown
    // paywall is one event.
    LaunchedEffect(Unit) {
        Observability.capture(AnalyticsEvent.PAYWALL_VIEWED, mapOf(AnalyticsProp.TRIGGER to source, AnalyticsProp.SOURCE to source, AnalyticsProp.VARIANT to AnalyticsValue.PAYWALL_VARIANT))
    }

    // Poll the profile after a purchase — the grant lands a few seconds after the call
    // returns (RevenueCat's webhook writes subscription_status). On success, close.
    suspend fun awaitGrant() {
        isChecking = true
        // A `for` loop, not `repeat`: `return@repeat` returns from the lambda
        // for that one iteration and the loop carries on, so once the grant
        // landed this skipped the delay and ran the remaining iterations
        // back-to-back — up to 12 calls to /profile/status with no pause.
        // `break` leaves the loop, which is what iOS already does.
        for (attempt in 0 until 12) {
            session.refreshProfile()
            if (session.hasFullAccess) break
            if (attempt < 11) kotlinx.coroutines.delay(1500)
        }
        isChecking = false
        if (session.hasFullAccess) onDismiss()
    }

    /// Sign-in first, then the store. Signed in already: straight to the store.
    fun buy(pkg: Package?) {
        val uid = userId
        if (uid == null) {
            pendingPkg = pkg; pendingRestore = false
            AuthSheetMode.nextSignUp = true
            Observability.capture(AnalyticsEvent.AUTH_PROMPTED, mapOf(AnalyticsProp.TRIGGER to (trigger ?: AnalyticsValue.Trigger.HOME_ROW).key))
            requestAuth()
            return
        }
        // Inside ModalBottomSheet (a dialog) LocalContext is a ContextThemeWrapper,
        // not the Activity: unwrap it, and never hand Play a finishing Activity.
        val activity = context.findActivity()?.takeUnless { it.isFinishing || it.isDestroyed } ?: return
        // Read before buying: once the trial is used, Play stops offering it.
        val startsTrial = pkg != null && pkg == yearlyPkg && purchases.yearlyFreeTrialDays != null
        scope.launch {
            if (purchases.purchase(activity, pkg, uid, source)) {
                // For the trial-ending reminder (TrialReminder). A no is fine.
                if (startsTrial && Build.VERSION.SDK_INT >= 33 && !PushRegistrar.notificationsAllowed(context)) {
                    notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
                awaitGrant()
            }
        }
    }

    fun restore() {
        if (userId == null) {
            pendingRestore = true; pendingPkg = null
            Observability.capture(AnalyticsEvent.AUTH_PROMPTED, mapOf(AnalyticsProp.TRIGGER to AnalyticsValue.Trigger.RESTORE.key))
            requestAuth()
            return
        }
        scope.launch { if (purchases.restore()) awaitGrant() }
    }

    // A tap that waited for sign-in must not charge someone who is already a
    // member — reinstalled, or bought on the web or the other store. The session
    // lands before the profile does, so wait for one before deciding. On doubt,
    // do nothing: a second tap costs a tap, a second charge costs money.
    suspend fun resumePendingBuy(pkg: Package) {
        isChecking = true
        // A `for` loop, not `repeat`: `return@repeat` only ends the current
        // iteration, so the poll would keep running after the profile arrived.
        for (attempt in 0 until 6) {
            if (attempt > 0) kotlinx.coroutines.delay(500)
            session.refreshProfile()
            if (session.profile.value != null) break
        }
        isChecking = false
        when (pendingBuyOutcome(session.profile.value != null, session.hasFullAccess)) {
            PendingBuyOutcome.ALREADY_MEMBER -> onDismiss()
            PendingBuyOutcome.PROCEED -> buy(pkg)
            // Leave the sheet open rather than guess un-subscribed: the person taps again.
            PendingBuyOutcome.ABANDON -> Unit
        }
    }

    // The tap that was waiting for sign-in continues on its own once the session
    // appears — no second tap. A restore is safe for an existing member; a buy is not.
    LaunchedEffect(userId) {
        if (userId == null) return@LaunchedEffect
        pendingPkg?.let { pendingPkg = null; resumePendingBuy(it) }
        if (pendingRestore) { pendingRestore = false; restore() }
    }

    val productsUnavailable = didLoadOffering && yearlyPkg == null
    var choice by remember { mutableStateOf(PlanChoice.YEARLY) }
    // One plan up front (yearly); the others sit behind "View all plans".
    var showAllPlans by remember { mutableStateOf(false) }
    // Short phones (iPhone SE-sized) get a shorter photo so the plans stay in view.
    val screenH = LocalConfiguration.current.screenHeightDp
    val heroH = minOf(300, (screenH * if (screenH < 640) 0.30f else 0.38f).toInt()).dp
    val sheetShape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)

    ModalBottomSheet(
        onDismissRequest = onDismiss, sheetState = sheetState,
        containerColor = FarmsyColors.cream, dragHandle = null, shape = sheetShape,
    ) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
            // A recipe photo with the promise on it. Nothing else up here.
            Box(Modifier.fillMaxWidth().height(heroH)) {
                Image(painterResource(R.drawable.paywall_hero), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
                    0f to Color.Black.copy(alpha = 0.25f), 0.4f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.65f))))
                Column(Modifier.align(Alignment.BottomStart).padding(horizontal = 20.dp).padding(bottom = 20.dp + 28.dp)) {
                    Text(stringResource(R.string.pro3_title), style = display(28.sp, FontWeight.SemiBold), color = Color.White)
                    Text(stringResource(R.string.pw_hero_sub), style = geist(15.sp), color = Color.White.copy(alpha = 0.88f))
                }
                Box(
                    Modifier.align(Alignment.TopEnd).padding(top = 12.dp, end = 8.dp).size(44.dp)
                        .clickable { onDismiss() },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(Modifier.size(32.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.35f)), contentAlignment = Alignment.Center) {
                        Icon(Icons.Filled.Close, stringResource(R.string.close), tint = Color.White, modifier = Modifier.size(16.dp))
                    }
                }
            }

            Column(
                Modifier.fillMaxWidth().offset(y = (-28).dp).clip(sheetShape).background(FarmsyColors.cream)
                    .padding(horizontal = 16.dp).padding(top = 20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                val trialDays = purchases.yearlyFreeTrialDays
                val yearlyPrice = purchases.yearlyPrice
                Steps(if (choice == PlanChoice.YEARLY) trialDays else null, yearlyPrice)

                purchaseError?.let {
                    Text(it, style = geist(14.sp, FontWeight.Medium), color = FarmsyColors.warnRed, textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth())
                }
                when {
                    isPurchasing || isChecking -> CircularProgressIndicator(color = FarmsyColors.farmGreen, modifier = Modifier.align(Alignment.CenterHorizontally))
                    productsUnavailable -> Text(
                        stringResource(R.string.memberships_cant_load),
                        style = geist(14.sp, FontWeight.Medium), color = FarmsyColors.inkMuted, textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                            scope.launch { purchases.loadOffering(force = true) }
                        },
                    )
                    yearlyPrice == null -> CircularProgressIndicator(color = FarmsyColors.farmGreen, modifier = Modifier.align(Alignment.CenterHorizontally))
                    else -> Column(
                        Modifier.fillMaxWidth().padding(top = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        // Yearly alone, preselected; Lifetime behind "View all plans".
                        Row(
                            Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
                        ) {
                            val pick: (PlanChoice) -> Unit = {
                                choice = it
                                Observability.capture(AnalyticsEvent.PLAN_SELECTED, mapOf(AnalyticsProp.PLAN to it.key, AnalyticsProp.SOURCE to source, AnalyticsProp.VARIANT to AnalyticsValue.PAYWALL_VARIANT))
                            }
                            PlanCard(PlanChoice.YEARLY, choice, stringResource(R.string.pro2_yearly),
                                stringResource(R.string.pw_per_year_arg, yearlyPrice),
                                purchases.yearlyWeeklyPrice?.let { stringResource(R.string.pw_per_week_arg, it) },
                                stringResource(R.string.pw_best_value), pick)
                            if (showAllPlans) purchases.lifetimePrice?.let {
                                PlanCard(PlanChoice.LIFETIME, choice, stringResource(R.string.pro2_lifetime), it,
                                    stringResource(R.string.pro2_pay_once), null, pick)
                            }
                        }
                        if (!showAllPlans && purchases.lifetimePrice != null) {
                            Text(stringResource(R.string.pw_view_all_plans), style = geist(14.sp, FontWeight.Medium), color = FarmsyColors.farmGreen,
                                modifier = Modifier.clickable { showAllPlans = true }.padding(4.dp))
                        }
                        val ctaLabel = when (choice) {
                            PlanChoice.LIFETIME -> stringResource(R.string.pro_buy_lifetime)
                            // The length comes from the store; "week" only when it is one.
                            PlanChoice.YEARLY -> when (trialDays) {
                                null -> stringResource(R.string.pro_get_yearly)
                                7 -> stringResource(R.string.pro2_start_free_week)
                                else -> stringResource(R.string.free_trial_days_arg, trialDays)
                            }
                        }
                        Text(
                            ctaLabel, style = geist(17.sp, FontWeight.SemiBold),
                            color = FarmsyColors.ink, textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().clip(CircleShape)
                                // Solid pumpkin: the one warm colour on a green page, no gradient.
                                .background(FarmsyColors.pumpkin)
                                // No second launch while the Play sheet is already on its way.
                                .clickable(enabled = !isPurchasing) {
                                    if (Haptics.enabled) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    when (choice) {
                                        PlanChoice.LIFETIME -> buy(lifetimePkg)
                                        PlanChoice.YEARLY -> buy(yearlyPkg)
                                    }
                                }
                                .padding(vertical = 17.dp),
                        )
                        if (choice == PlanChoice.YEARLY) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Filled.Check, null, tint = FarmsyColors.farmGreen, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.pw_no_commitment), style = geist(13.sp, FontWeight.Medium), color = FarmsyColors.farmGreen)
                            }
                        }
                        // Only for someone who would get a trial: without one the main
                        // button already buys straight away. Hidden until Play has the product.
                        val noTrial = noTrialPkg
                        if (choice == PlanChoice.YEARLY && trialDays != null && noTrial != null) {
                            Column(
                                Modifier.fillMaxWidth().clip(CircleShape).border(1.5.dp, FarmsyColors.farmGreenMap, CircleShape)
                                    .clickable(enabled = !isPurchasing) { buy(noTrial) }.padding(vertical = 10.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Text(stringResource(R.string.pw_skip_trial), style = geist(15.sp, FontWeight.SemiBold), color = FarmsyColors.farmGreen)
                                Text(stringResource(R.string.pw_skip_trial_price_arg, noTrial.product.price.formatted), style = geist(12.sp), color = FarmsyColors.farmGreen)
                            }
                        }
                        // Play's auto-renew disclosure for the picked plan.
                        Text(
                            when (choice) {
                                PlanChoice.LIFETIME -> stringResource(R.string.pro2_legal_lifetime)
                                PlanChoice.YEARLY -> trialDays?.let { stringResource(R.string.pro2_legal_trial_arg, it, yearlyPrice) }
                                    ?: stringResource(R.string.pro2_legal_year_arg, yearlyPrice)
                            },
                            style = geist(12.sp), color = FarmsyColors.inkMuted, textAlign = TextAlign.Center,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            val link = geist(13.sp)
                            Text(stringResource(R.string.restore_purchases), style = link, color = FarmsyColors.inkMuted,
                                modifier = Modifier.clickable { restore() })
                            Text(stringResource(R.string.pro2_terms), style = link, color = FarmsyColors.inkMuted,
                                modifier = Modifier.clickable { uriHandler.openUri("https://farmsy.app/terms") })
                            Text(stringResource(R.string.pro2_privacy), style = link, color = FarmsyColors.inkMuted,
                                modifier = Modifier.clickable { uriHandler.openUri("https://farmsy.app/privacy") })
                        }
                    }
                }
            }
        }
    }
}

/// Which card is picked. Yearly by default — it carries the trial.
private enum class PlanChoice(val key: String) {
    YEARLY(AnalyticsValue.Plan.YEARLY.key), LIFETIME(AnalyticsValue.Plan.LIFETIME.key)
}

/// Three short lines: how the free trial runs (dates from the store's trial
/// length), or — without a trial — what the membership opens. Twin of iOS `steps`.
@Composable
private fun Steps(trialDays: Int?, yearlyPrice: String?) {
    val rows: List<Pair<String, String>> = if (trialDays != null && yearlyPrice != null) {
        val fmt = DateTimeFormatter.ofPattern("d MMM", Locale.getDefault())
        val end = LocalDate.now().plusDays(trialDays.toLong())
        buildList {
            add(stringResource(R.string.today) to stringResource(R.string.pw_step_today))
            // TrialReminder fires two days before the end; only promise it when it can.
            if (trialDays > 2) add(end.minusDays(2).format(fmt) to stringResource(R.string.pw_step_remind))
            add(end.format(fmt) to stringResource(R.string.pw_step_charge_arg, yearlyPrice))
        }
    } else listOf(
        stringResource(R.string.pw_row_dishes) to stringResource(R.string.pw_row_dishes_sub),
        stringResource(R.string.pw_row_preserve) to stringResource(R.string.pw_row_preserve_sub),
        stringResource(R.string.pw_row_store) to stringResource(R.string.pw_row_store_sub),
    )
    val timeline = trialDays != null && yearlyPrice != null
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(if (timeline) R.string.pw_trial_title else R.string.pw_what_title),
            style = geist(17.sp, FontWeight.SemiBold), color = FarmsyColors.ink)
        rows.forEachIndexed { i, (title, sub) ->
            Row(Modifier.semantics(mergeDescendants = true) {}, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                val tint = if (i == 0) FarmsyColors.farmGreen else FarmsyColors.farmGreenMap
                if (timeline) {
                    Box(Modifier.size(20.dp).clip(CircleShape).background(tint), contentAlignment = Alignment.Center) {
                        Text("${i + 1}", style = geist(12.sp, FontWeight.SemiBold), color = Color.White)
                    }
                } else {
                    Icon(Icons.Filled.CheckCircle, null, tint = tint, modifier = Modifier.size(20.dp))
                }
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(title, style = geist(15.sp, FontWeight.SemiBold), color = FarmsyColors.ink)
                    Text(sub, style = geist(14.sp), color = FarmsyColors.inkMuted)
                }
            }
        }
    }
}

/// One plan card. Twin of iOS `planCard`.
@Composable
private fun RowScope.PlanCard(
    c: PlanChoice, choice: PlanChoice, title: String, price: String, detail: String?, badge: String?,
    onPick: (PlanChoice) -> Unit,
) {
    val on = c == choice
    val haptics = LocalHapticFeedback.current
    val shape = RoundedCornerShape(16.dp)
    val priceStyle = geist(if (c == PlanChoice.YEARLY) 22.sp else 19.sp, FontWeight.SemiBold)
    val detailStyle = geist(12.sp, FontWeight.Medium)
    // The Row sizes the cards with IntrinsicSize.Min, and FitText is a
    // BoxWithConstraints, which throws when asked its intrinsic height: the sheet
    // crashed the app on every open. A fixed one-line height answers for it.
    // Measured, not hard-coded, so it follows the font scale.
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val priceHeight = remember(priceStyle, density) {
        with(density) { measurer.measure("0", style = priceStyle, maxLines = 1).size.height.toDp() }
    }
    val detailHeight = remember(detailStyle, density) {
        with(density) { measurer.measure("0", style = detailStyle, maxLines = 1).size.height.toDp() }
    }
    Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier.padding(top = if (badge != null) 11.dp else 0.dp).fillMaxSize().clip(shape)
                .background(if (on) FarmsyColors.farmGreenSoft else FarmsyColors.surface)
                .border(if (on) 2.dp else 1.dp, if (on) FarmsyColors.farmGreenMap else FarmsyColors.hairline, shape)
                .selectable(selected = on) {
                    if (Haptics.enabled) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onPick(c)
                }
                .padding(horizontal = 4.dp).padding(top = if (badge != null) 18.dp else 14.dp, bottom = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
        ) {
            Text(title, style = geist(14.sp, if (on) FontWeight.SemiBold else FontWeight.Medium),
                color = if (on) FarmsyColors.farmGreen else FarmsyColors.ink)
            // No fillMaxWidth: FitText's Text wraps its own width, so textAlign can't
            // centre it in a full-width box. The Column centres it instead.
            FitText(price, style = priceStyle,
                color = FarmsyColors.ink, textAlign = TextAlign.Center, modifier = Modifier.height(priceHeight))
            detail?.let {
                FitText(it, style = detailStyle, color = if (c == PlanChoice.YEARLY) FarmsyColors.farmGreen else FarmsyColors.inkMuted,
                    textAlign = TextAlign.Center, modifier = Modifier.height(detailHeight))
            }
        }
        badge?.let {
            Text(it, style = geist(11.sp, FontWeight.SemiBold), color = Color.White, maxLines = 1,
                modifier = Modifier.clip(CircleShape).background(FarmsyColors.farmGreenMap).padding(horizontal = 9.dp, vertical = 3.dp))
        }
    }
}

/// The Activity behind a Compose context, unwrapping dialog/theme wrappers.
private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
