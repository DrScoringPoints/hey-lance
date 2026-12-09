package com.heylance.app

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.res.Resources
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import android.view.WindowInsets
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import java.util.ArrayDeque

class AutoTapService : AccessibilityService() {

    private enum class Phase { FIND_ROW, VERIFY_CHAT, DICTATE, VERIFY_DICTATION }

    // All tree walking, logging and gestures run on this worker thread. The
    // accessibility callbacks arrive on the main thread, and walking another
    // app's node tree is a binder call per node, so doing it there stalls the
    // main thread and Android raises "Hey Lance isn't responding".
    private val worker = HandlerThread("hey-lance-a11y").apply { start() }
    private val handler = Handler(worker.looper)
    private val prefsStore by lazy { Prefs(applicationContext) }
    @Volatile private var latestPkg: String? = null
    @Volatile private var eventQueued = false
    private val eventRunnable = Runnable {
        eventQueued = false
        handleEvent(latestPkg)
    }
    private var lastTapAt = 0L
    private var currentTarget: String? = null
    private var session: AutoTapPolicy.Session? = null
    private var phase = Phase.FIND_ROW
    private var scrollState = ScrollSearch.State()
    private var lastScrollStep: ScrollSearch.Step? = null
    private var alreadyGestured = false
    private var alreadyRetried = false
    private var backTries = 0
    private var wantDictation = false
    private var botName = ""
    private var botLabel = ""
    private val log = StringBuilder()
    /** 2.0.11: writes this session into the shared log without wiping earlier attempts. */
    private val sessionLogWriter = AutoTapLogRetention.SessionWriter()
    private var tickScheduled = false
    private var scheduledPrefs: Prefs? = null
    private var dictateStartedAt = 0L
    private var imeBackUsed = false
    private var lastBackAtMs = 0L
    private var otherSinceMs = 0L
    private var leftSinceMs = 0L
    private var relaunched = false
    private var clickedRow = false
    private var currentKind: ScreenClassifier.Kind? = null
    private var trailingScanQueued = false
    private val trailingScan = Runnable {
        trailingScanQueued = false
        scanDictationNow()
    }
    private val tickRunnable = Runnable {
        tickScheduled = false
        val p = scheduledPrefs ?: return@Runnable
        tick(p)
    }

    private fun scheduleTick(prefs: Prefs, delayMs: Long, replace: Boolean) {
        scheduledPrefs = prefs
        if (tickScheduled && !replace) return
        if (tickScheduled) handler.removeCallbacks(tickRunnable)
        tickScheduled = true
        handler.postDelayed(tickRunnable, delayMs)
    }

    private fun cancelTicks() {
        tickScheduled = false
        handler.removeCallbacks(tickRunnable)
        handler.removeCallbacksAndMessages(null)
        // removeCallbacksAndMessages also drops a pending eventRunnable or
        // trailing scan. 2.0.9 left eventQueued=true after that, so every later
        // window event returned early and auto-tap stopped reacting to Grok Bot.
        eventQueued = false
        trailingScanQueued = false
    }

    private fun isImePackage(pkg: String): Boolean {
        val n = pkg.lowercase()
        return n.contains("inputmethod") || n.contains("keyboard") ||
            n.contains("ime") || n.contains("swiftkey") || n.contains("gboard")
    }

    private fun logLine(text: String) {
        val body = if (text.endsWith("\n")) text else "$text\n"
        log.append(WakeClock.prefix()).append(' ').append(body)
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        AutoTapHealth.onConnected(SystemClock.elapsedRealtime())
        handler.post { prefsStore.appendAutoTapLog("a11y connected v${appVersion()}") }
    }

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        if (instance === this) {
            instance = null
            AutoTapHealth.onDisconnected()
            runCatching { prefsStore.appendAutoTapLog("a11y unbound (Accessibility turned off or service stopped)") }
        }
        return super.onUnbind(intent)
    }

    private fun appVersion(): String = runCatching {
        packageManager.getPackageInfo(packageName, 0).versionName
    }.getOrNull() ?: "?"


    override fun onDestroy() {
        if (instance === this) {
            instance = null
            AutoTapHealth.onDisconnected()
        }
        handler.removeCallbacksAndMessages(null)
        worker.quitSafely()
        super.onDestroy()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Main thread: stay cheap. Record the package and hand off.
        val pkgName = event?.packageName?.toString()
        if (event?.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            ForegroundTracker.onWindowPackage(pkgName)
            if (!pkgName.isNullOrBlank() && !isImePackage(pkgName) &&
                pkgName != prefsStore.resolvedGrokBotPackage()
            ) {
                // Left Grok Bot: its dictation can't be running in front any more.
                // This event is dropped below, so clear the flag here.
                ForegroundTracker.setDictationUiActive(false)
            }
        }
        latestPkg = pkgName
        // Outside an auto-tap session and the short post-wake window, only Grok
        // Bot's own window events matter (to notice its dictation UI). Events
        // from every other app are dropped here instead of waking the worker.
        if (!autoTapPending() && pkgName != prefsStore.resolvedGrokBotPackage() &&
            !(pkgName != null && isImePackage(pkgName) && dictationWatchActive())
        ) {
            return
        }
        if (eventQueued) return
        eventQueued = true
        handler.postDelayed(eventRunnable, EVENT_COALESCE_MS)
    }

    private fun autoTapPending(): Boolean =
        session != null || prefsStore.autoTapTarget() != null

    /** True if Grok Bot dictation might be running: we tapped its mic, or last saw its dictation UI. */
    private fun dictationWatchActive(): Boolean =
        ForegroundTracker.dictationUiActive || ForegroundTracker.dictationTappedAtMs > 0L

    private var lastDictationScanAt = 0L

    private fun scanDictationNow() {
        lastDictationScanAt = SystemClock.elapsedRealtime()
        val nodes = snapshotNodes()
        ForegroundTracker.setDictationUiActive(DictationMatcher.isDictationUiActive(nodes))
    }

    private fun handleEvent(pkgName: String?) {
        val prefs = prefsStore
        val targetPkg = prefs.resolvedGrokBotPackage()
        if (pkgName == targetPkg) {
            val now = SystemClock.elapsedRealtime()
            if (now - lastDictationScanAt >= DICTATION_SCAN_MS) {
                scanDictationNow()
            } else if (!trailingScanQueued) {
                // 2.0.8 dropped events inside the 500 ms window, so the last change
                // (dictation ending) could go unseen. Rescan once the window ends.
                trailingScanQueued = true
                handler.postDelayed(trailingScan, DICTATION_SCAN_MS - (now - lastDictationScanAt) + 20L)
            }
        } else if (!pkgName.isNullOrBlank() && pkgName != targetPkg && !isImePackage(pkgName)) {
            ForegroundTracker.setDictationUiActive(false)
        }
        val target = prefs.autoTapTarget() ?: return
        // Events from the IME or Grok Bot should still drive auto-tap; the
        // Grok Bot window is resolved in tick() via getWindows().
        if (pkgName != targetPkg && !pkgName.isNullOrBlank() && !isImePackage(pkgName) && session == null) {
            return
        }
        if (currentTarget != target.first) beginSession(prefs, target.first, target.second)
        // Do not cancel a pending tick. 2.0.4 postponed work forever on
        // TYPE_WINDOW_CONTENT_CHANGED and hit the duration cap with a two-line log.
        scheduleTick(prefs, AutoTapTiming.delayMs(AutoTapTiming.After.EVENT), replace = false)
    }

    override fun onInterrupt() {}

    private fun onKick() {
        AutoTapHealth.onKickAck(SystemClock.elapsedRealtime())
        val prefs = prefsStore
        val target = prefs.autoTapTarget() ?: run {
            prefs.appendAutoTapLog("kick: no auto-tap target; nothing to do")
            return
        }
        beginSession(prefs, target.first, target.second)
        scheduleTick(prefs, AutoTapTiming.delayMs(AutoTapTiming.After.KICK), replace = true)
    }

    private fun persistSessionLog(prefs: Prefs) {
        prefs.writeAutoTapSession(sessionLogWriter, log.toString())
    }

    private fun beginSession(prefs: Prefs, name: String, label: String) {
        sessionLogWriter.onBeginSession(AutoTapLogRetention.launchSerial())
        botName = name
        botLabel = label
        currentTarget = name
        session = AutoTapPolicy.Session(SystemClock.elapsedRealtime())
        phase = Phase.FIND_ROW
        scrollState = ScrollSearch.State()
        lastScrollStep = null
        alreadyGestured = false
        alreadyRetried = false
        backTries = 0
        dictateStartedAt = 0L
        imeBackUsed = false
        lastBackAtMs = 0L
        otherSinceMs = 0L
        leftSinceMs = 0L
        relaunched = false
        clickedRow = false
        currentKind = null
        val bot = prefs.bots().find { it.name == name }
        wantDictation = bot == null || (bot.type == BotEntry.Type.GROK_BOT && bot.shouldStartDictation(prefs.startDictation))
        log.setLength(0)
        logLine("start v" + appVersion() + " target=" + name + " label=" + label + " dictate=" + wantDictation +
            " lastChat=" + prefs.lastChatBot)
        persistSessionLog(prefs)
    }

    private fun stopSession(prefs: Prefs, extra: String) {
        cancelTicks()
        if (extra.isNotBlank()) logLine(extra.trimEnd())
        logLine(WakeClock.summary())
        persistSessionLog(prefs)
        prefs.clearAutoTapTarget()
        currentTarget = null
        session = null
        phase = Phase.FIND_ROW
        if (!ForegroundTracker.isDictationActive()) {
            // leave a just-tapped dictation window alone
        }
    }

    private fun tick(prefs: Prefs) {
        val targetPkg = prefs.resolvedGrokBotPackage()
        val resolved = resolveGrokRoot(targetPkg)
        val root = resolved?.root
        val pkg = resolved?.pkg
        val sess = session ?: AutoTapPolicy.Session(SystemClock.elapsedRealtime()).also { session = it }
        val now = SystemClock.elapsedRealtime()
        val decision = AutoTapPolicy.decide(sess, now, pkg, targetPkg)
        val packed = if (root != null) collectScreenNodes(root) else emptyList()
        val nodes = packed.map { it.hint }
        val kind = if (root != null) ScreenClassifier.classify(nodes) else null
        val header = if (root != null) headerOk(packed, botName, botLabel) else false
        val roster = packed.any { it.hint.inRoster() || ScreenClassifier.isRosterId(it.hint.viewId) }
        val composer = ScreenClassifier.hasComposer(nodes)
        if (pkg == targetPkg) WakeClock.markFront()
        currentKind = kind
        if (kind == ScreenClassifier.Kind.OTHER && pkg == targetPkg) {
            if (otherSinceMs == 0L) otherSinceMs = now
        } else {
            otherSinceMs = 0L
        }
        if (pkg == targetPkg) {
            leftSinceMs = 0L
        } else if (backTries > 0 && leftSinceMs == 0L) {
            leftSinceMs = now
        }
        log.append(WakeClock.prefix()).append(' ').append("tick phase=").append(phase)
            .append(" elapsed=").append(now - sess.startedAtMs)
            .append(" attempts=").append(sess.attempts)
            .append(" pkg=").append(pkg)
            .append(" targetPkg=").append(targetPkg)
            .append(" root=").append(resolved?.source ?: "null")
            .append(" window=").append(resolved?.windowClass)
            .append(" decision=").append(decision)
            .append(" screen=").append(kind)
            .append(" roster=").append(roster)
            .append(" composer=").append(composer)
            .append(" header=").append(header)
            .append('\n')
        persistSessionLog(prefs)
        if (decision == AutoTapPolicy.Action.WAIT) {
            if (BackPolicy.shouldRelaunch(
                    backTries, relaunched, pkg, targetPkg,
                    pkg != null && isImePackage(pkg), now, leftSinceMs,
                )
            ) {
                relaunchTarget(prefs, targetPkg, pkg)
            }
            scheduleTick(prefs, AutoTapTiming.delayMs(AutoTapTiming.After.ACTION), replace = true)
            root?.recycle()
            return
        }
        if (decision != AutoTapPolicy.Action.PROCEED) {
            stopSession(prefs, "retry cap; stop (${AutoTapPolicy.capReason(sess, now)})\n")
            root?.recycle()
            return
        }
        if (root == null) {
            log.append("root null after proceed; wait\n")
            persistSessionLog(prefs)
            scheduleTick(prefs, AutoTapTiming.delayMs(AutoTapTiming.After.ACTION), replace = true)
            return
        }
        try {
            when (phase) {
                Phase.FIND_ROW -> tickFindRow(prefs, root)
                Phase.VERIFY_CHAT -> tickVerifyChat(prefs, root)
                Phase.DICTATE -> tickDictate(prefs, root)
                Phase.VERIFY_DICTATION -> tickVerifyDictation(prefs, root)
            }
        } finally {
            root.recycle()
        }
    }

    private data class ResolvedRoot(
        val root: AccessibilityNodeInfo,
        val pkg: String?,
        val windowClass: String?,
        val source: String,
    )

    private fun resolveGrokRoot(targetPkg: String): ResolvedRoot? {
        val active = rootInActiveWindow
        val activePkg = active?.packageName?.toString()
        val activeClass = active?.className?.toString()
        if (activePkg == targetPkg) {
            return ResolvedRoot(active!!, activePkg, activeClass, "active")
        }
        val wins: List<AccessibilityWindowInfo> = try {
            windows ?: emptyList()
        } catch (_: Exception) {
            emptyList()
        }
        for (w in wins) {
            val r = try { w.root } catch (_: Exception) { null } ?: continue
            val p = r.packageName?.toString()
            if (p == targetPkg) {
                active?.recycle()
                return ResolvedRoot(r, p, r.className?.toString() ?: w.title?.toString(), "windows")
            }
            r.recycle()
        }
        if (active != null) {
            return ResolvedRoot(active, activePkg, activeClass, "active-other")
        }
        return null
    }

    private fun headerOk(packed: List<PackedScreen>, name: String, label: String): Boolean {
        val scr = screen()
        return ScreenClassifier.headerMatches(
            packed.map { it.hint },
            name,
            label,
            ScreenClassifier.Screen(scr.width, scr.height, scr.insetTop),
        )
    }

    private fun tickFindRow(prefs: Prefs, root: AccessibilityNodeInfo) {
        val packed = collectScreenNodes(root)
        val nodes = packed.map { it.hint }
        val kind = ScreenClassifier.classify(nodes)
        val headerOk = headerOk(packed, botName, botLabel)
        val rowHint = ScreenClassifier.findRosterRow(nodes, botName, botLabel)
        val row = packed.firstOrNull { it.hint === rowHint }?.node
        val scr = screen()
        val band = ScreenClassifier.Screen(scr.width, scr.height, scr.insetTop)
        val others = prefs.bots().filter { it.type == BotEntry.Type.GROK_BOT && it.name != botName }
        val otherBot = if (kind == ScreenClassifier.Kind.CHAT && !headerOk) {
            ScreenClassifier.headerBot(nodes, others.map { it.name to it.matchLabel.ifBlank { it.name } }, band)
        } else {
            null
        }
        val lastChatWasTarget = prefs.lastChatBot == botName
        val action = AutoTapFlow.decide(
            screen = kind,
            targetHeaderMatches = headerOk,
            rowVisibleInRoster = row != null,
            wantDictation = wantDictation,
            backTries = backTries,
            headerShowsOtherBot = otherBot != null,
            lastChatWasTarget = lastChatWasTarget,
        )
        log.append("find screen=").append(kind)
            .append(" header=").append(headerOk)
            .append(" row=").append(row != null)
            .append(" otherBot=").append(otherBot)
            .append(" lastChatWasTarget=").append(lastChatWasTarget)
            .append(" action=").append(action).append('\n')
        if (kind == ScreenClassifier.Kind.CHAT && !headerOk) {
            log.append("  top band: ").append(ScreenClassifier.topBandLabels(nodes, band).joinToString(" | ")).append('\n')
        }
        when (action) {
            AutoTapFlow.Action.START_DICTATION -> {
                WakeClock.markChat()
                prefs.lastChatBot = botName
                alreadyGestured = false
                alreadyRetried = false
                phase = Phase.DICTATE
                log.append("already in target chat; start dictation\n")
                persistSessionLog(prefs)
                scheduleTick(prefs, AutoTapTiming.delayMs(AutoTapTiming.After.ACTION), replace = true)
            }
            AutoTapFlow.Action.DONE -> {
                prefs.lastChatBot = botName
                stopSession(prefs, "already in target chat\n")
            }
            AutoTapFlow.Action.CLICK_ROW -> {
                if (row != null) clickNode(prefs, row, then = Phase.VERIFY_CHAT)
                else stopSession(prefs, "row vanished\n")
            }
            AutoTapFlow.Action.WALK_LIST -> walkRoster(prefs, root)
            AutoTapFlow.Action.OPEN_SIDEBAR -> openSidebar(prefs, root)
            AutoTapFlow.Action.BACK -> pressBack(prefs, "screen=$kind")
            AutoTapFlow.Action.STOP -> stopSession(prefs, "stopped on $kind after $backTries backs\n")
        }
    }

    private fun walkRoster(prefs: Prefs, root: AccessibilityNodeInfo) {
        val fingerprint = visibleRowFingerprint(root)
        val step = ScrollSearch.next(
            rowVisible = false,
            sidebarOpen = true,
            fingerprint = fingerprint,
            lastStep = lastScrollStep,
            state = scrollState,
        )
        log.append("walk step=").append(step).append(" fp=").append(fingerprint).append('\n')
        when (step) {
            ScrollSearch.Step.FOUND, ScrollSearch.Step.OPEN_SIDEBAR -> {
                // Roster is already open in WALK_LIST; treat stray OPEN as a no-op retry.
                scheduleTick(prefs, AutoTapTiming.delayMs(AutoTapTiming.After.ACTION), replace = true)
            }
            ScrollSearch.Step.SCROLL_FORWARD, ScrollSearch.Step.SCROLL_BACKWARD -> {
                lastScrollStep = step
                session?.let { AutoTapPolicy.recordAction(it) }
                val scroller = findRosterScroller(root)
                val a11y = if (step == ScrollSearch.Step.SCROLL_FORWARD) {
                    AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
                } else {
                    AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
                }
                val ok = scroller?.performAction(a11y) == true
                log.append("scroll action=").append(a11y).append(" ok=").append(ok).append('\n')
                persistSessionLog(prefs)
                scheduleTick(prefs, AutoTapTiming.delayMs(AutoTapTiming.After.ACTION), replace = true)
            }
            ScrollSearch.Step.SWIPE_FORWARD, ScrollSearch.Step.SWIPE_BACKWARD -> {
                lastScrollStep = step
                session?.let { AutoTapPolicy.recordAction(it) }
                val scroller = findRosterScroller(root)
                val ok = swipeScroller(scroller, forward = step == ScrollSearch.Step.SWIPE_FORWARD)
                log.append("swipe forward=").append(step == ScrollSearch.Step.SWIPE_FORWARD)
                    .append(" ok=").append(ok).append('\n')
                persistSessionLog(prefs)
                scheduleTick(prefs, AutoTapTiming.delayMs(AutoTapTiming.After.ACTION), replace = true)
            }
            ScrollSearch.Step.STOP -> stopSession(prefs, "list walk stopped without a row\n")
        }
    }

    private fun openSidebar(prefs: Prefs, root: AccessibilityNodeInfo) {
        lastScrollStep = ScrollSearch.Step.OPEN_SIDEBAR
        scrollState = ScrollSearch.State()
        val nav = pickSidebar(root)
        if (nav != null) {
            log.append("open sidebar: nav control\n")
            clickNode(prefs, nav, then = Phase.FIND_ROW, verify = false)
            scheduleTick(prefs, AutoTapTiming.delayMs(AutoTapTiming.After.ACTION), replace = true)
            return
        }
        pressBack(prefs, "open sidebar")
    }

    private fun pressBack(prefs: Prefs, reason: String) {
        val now = SystemClock.elapsedRealtime()
        if (!BackPolicy.mayPressBack(currentKind, now, lastBackAtMs, otherSinceMs)) {
            // Last Back is still animating, or this is a transition frame. Look again.
            scheduleTick(prefs, AutoTapTiming.delayMs(AutoTapTiming.After.ACTION), replace = true)
            return
        }
        lastBackAtMs = now
        backTries += 1
        session?.let { AutoTapPolicy.recordAction(it) }
        phase = Phase.FIND_ROW
        alreadyGestured = false
        alreadyRetried = false
        scrollState = ScrollSearch.State()
        lastScrollStep = null
        log.append("BACK (").append(reason).append(") try=").append(backTries).append('\n')
        persistSessionLog(prefs)
        performGlobalAction(GLOBAL_ACTION_BACK)
        scheduleTick(prefs, AutoTapTiming.delayMs(AutoTapTiming.After.ACTION), replace = true)
    }

    /** One of our Backs left Grok Bot. Bring it back (never a Hey Lance screen) and carry on. */
    private fun relaunchTarget(prefs: Prefs, targetPkg: String, frontPkg: String?) {
        relaunched = true
        val launch = packageManager.getLaunchIntentForPackage(targetPkg)
        if (launch == null) {
            log.append("relaunch: $targetPkg not installed\n")
            persistSessionLog(prefs)
            return
        }
        log.append("relaunch: Back left Grok Bot (front=").append(frontPkg).append("); reopening\n")
        persistSessionLog(prefs)
        launch.addFlags(
            android.content.Intent.FLAG_ACTIVITY_NEW_TASK or
                android.content.Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or
                android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP
        )
        ForegroundTracker.markLaunched(targetPkg)
        try {
            startActivity(launch)
        } catch (e: Exception) {
            log.append("relaunch failed: ").append(e.javaClass.simpleName).append('\n')
        }
        backTries = 0
        lastBackAtMs = 0L
        leftSinceMs = 0L
        phase = Phase.FIND_ROW
    }

    private fun tickVerifyChat(prefs: Prefs, root: AccessibilityNodeInfo) {
        val packed = collectScreenNodes(root)
        val nodes = packed.map { it.hint }
        val kind = ScreenClassifier.classify(nodes)
        val headerSeen = headerOk(packed, botName, botLabel)
        // We just clicked this bot's roster row and landed in a chat. If Grok Bot
        // does not expose the title, trust the click rather than backing out again.
        val headerOk = headerSeen || (clickedRow && kind == ScreenClassifier.Kind.CHAT)
        log.append("verify screen=").append(kind).append(" header=").append(headerSeen)
            .append(" trustedRowClick=").append(headerOk && !headerSeen).append('\n')
        if (kind == ScreenClassifier.Kind.CHAT && !headerSeen) {
            val scr = screen()
            log.append("  top band: ").append(
                ScreenClassifier.topBandLabels(nodes, ScreenClassifier.Screen(scr.width, scr.height, scr.insetTop))
                    .joinToString(" | ")
            ).append('\n')
        }
        if (kind == ScreenClassifier.Kind.PROFILE || kind == ScreenClassifier.Kind.OTHER) {
            val follow = AutoTapFlow.decide(kind, headerOk, false, wantDictation, backTries)
            if (follow == AutoTapFlow.Action.BACK) {
                pressBack(prefs, "verify landed on $kind")
                return
            }
            stopSession(prefs, "verify stopped on $kind\n")
            return
        }
        if (kind == ScreenClassifier.Kind.CHAT && !headerOk) {
            phase = Phase.FIND_ROW
            scheduleTick(prefs, AutoTapTiming.delayMs(AutoTapTiming.After.ACTION), replace = true)
            return
        }
        if (kind == ScreenClassifier.Kind.HOME) {
            phase = Phase.FIND_ROW
            scheduleTick(prefs, AutoTapTiming.delayMs(AutoTapTiming.After.ACTION), replace = true)
            return
        }
        val follow = ClickPolicy.followUp(headerOk, alreadyGestured, alreadyRetried)
        log.append("verify follow=").append(follow).append('\n')
        when (follow) {
            ClickPolicy.FollowUp.SUCCESS -> {
                WakeClock.markChat()
                prefs.lastChatBot = botName
                if (wantDictation) {
                    alreadyGestured = false
                    alreadyRetried = false
                    phase = Phase.DICTATE
                    scheduleTick(prefs, AutoTapTiming.delayMs(AutoTapTiming.After.ACTION), replace = true)
                } else {
                    stopSession(prefs, "opened chat\n")
                }
            }
            ClickPolicy.FollowUp.GESTURE_TAP -> {
                alreadyGestured = true
                val rowHint = ScreenClassifier.findRosterRow(nodes, botName, botLabel)
                val row = packed.firstOrNull { it.hint === rowHint }?.node
                if (row != null) gestureTapNode(row)
                scheduleTick(prefs, AutoTapTiming.delayMs(AutoTapTiming.After.ACTION), replace = true)
            }
            ClickPolicy.FollowUp.RETRY_ONCE -> {
                alreadyRetried = true
                alreadyGestured = false
                phase = Phase.FIND_ROW
                scheduleTick(prefs, AutoTapTiming.delayMs(AutoTapTiming.After.ACTION), replace = true)
            }
            ClickPolicy.FollowUp.GIVE_UP -> {
                if (wantDictation && kind == ScreenClassifier.Kind.CHAT && headerOk) {
                    phase = Phase.DICTATE
                    scheduleTick(prefs, AutoTapTiming.delayMs(AutoTapTiming.After.ACTION), replace = true)
                } else {
                    stopSession(prefs, "click did not open the chat\n")
                }
            }
        }
        persistSessionLog(prefs)
    }

    private fun tickDictate(prefs: Prefs, root: AccessibilityNodeInfo) {
        if (dictateStartedAt == 0L) dictateStartedAt = SystemClock.elapsedRealtime()
        val waited = SystemClock.elapsedRealtime() - dictateStartedAt
        val dictateKind = ScreenClassifier.classify(collectScreenNodes(root).map { it.hint })
        if (dictateKind == ScreenClassifier.Kind.PROFILE || dictateKind == ScreenClassifier.Kind.OTHER) {
            val follow = AutoTapFlow.decide(dictateKind, false, false, wantDictation, backTries)
            if (follow == AutoTapFlow.Action.BACK) {
                pressBack(prefs, "dictate landed on $dictateKind")
                return
            }
            stopSession(prefs, "dictate stopped on $dictateKind\n")
            return
        }
        if (dictateKind != ScreenClassifier.Kind.CHAT) {
            log.append("dictate: waiting for chat (screen=").append(dictateKind)
                .append(" wait=").append(waited).append("ms)\n")
            persistSessionLog(prefs)
            if (AutoTapTiming.dictateTimedOut(waited)) {
                stopSession(prefs, "dictate: composer never appeared\n")
                return
            }
            scheduleTick(prefs, AutoTapTiming.delayMs(AutoTapTiming.After.ACTION), replace = true)
            return
        }
        val packed = collectDictationNodes(root)
        val hints = packed.map { it.hint }
        val row = DictationMatcher.composerRow(hints)
        log.append("dictate wait=").append(waited).append("ms composerRow=").append(row.size).append('\n')
        val toLog = if (row.isNotEmpty()) row else hints.filter { it.clickable }.take(16)
        if (row.isEmpty()) log.append("dictate: no composer row; clickable nodes:\n")
        else log.append("dictate candidates near composer:\n")
        for (n in toLog) {
            log.append("  ").append(DictationMatcher.describe(n)).append('\n')
        }
        val picked = DictationMatcher.pickDictationButton(hints)
        val active = DictationMatcher.isDictationUiActive(hints)
        // "Start dictation" means idle — always tap it. Do not treat our own
        // mic-yield flag or a loose "listening" label as already dictating.
        ForegroundTracker.setDictationUiActive(active && picked == null)
        if (active && picked == null) {
            persistSessionLog(prefs)
            stopSession(prefs, "dictation already active\n")
            return
        }
        if (picked == null) {
            if (AutoTapTiming.shouldDismissIme(waited, imeBackUsed)) {
                imeBackUsed = true
                log.append("dictate: dismissing keyboard once to reveal the composer mic\n")
                persistSessionLog(prefs)
                performGlobalAction(GLOBAL_ACTION_BACK)
                scheduleTick(prefs, AutoTapTiming.delayMs(AutoTapTiming.After.ACTION), replace = true)
                return
            }
            if (AutoTapTiming.dictateTimedOut(waited)) {
                stopSession(prefs, "dictate: no mic after ${waited}ms\n")
                return
            }
            log.append("dictate: no mic button yet; retry\n")
            persistSessionLog(prefs)
            scheduleTick(prefs, AutoTapTiming.delayMs(AutoTapTiming.After.ACTION), replace = true)
            return
        }
        log.append("dictate: picked ").append(DictationMatcher.describe(picked)).append('\n')
        val target = packed.firstOrNull { it.hint === picked }
            ?: packed.firstOrNull { it.hint.contentDescription == picked.contentDescription && it.hint.left == picked.left }
        if (target == null) {
            log.append("dictate: picked node lost\n")
            persistSessionLog(prefs)
            scheduleTick(prefs, AutoTapTiming.delayMs(AutoTapTiming.After.ACTION), replace = true)
            return
        }
        WakeClock.markMic()
        ForegroundTracker.markDictationTapped()
        val clicked = clickAccessibility(target.node)
        log.append("dictate: click ok=").append(clicked)
        if (!clicked) {
            val gest = gestureTapNode(target.node)
            log.append(" gesture=").append(gest)
        }
        log.append('\n')
        alreadyGestured = !clicked
        alreadyRetried = false
        phase = Phase.VERIFY_DICTATION
        persistSessionLog(prefs)
        scheduleTick(prefs, AutoTapTiming.delayMs(AutoTapTiming.After.ACTION), replace = true)
    }

    private fun tickVerifyDictation(prefs: Prefs, root: AccessibilityNodeInfo) {
        val nodes = collectDictationNodes(root)
        val active = DictationMatcher.isDictationUiActive(nodes.map { it.hint })
        ForegroundTracker.setDictationUiActive(active)
        val follow = ClickPolicy.followUp(active, alreadyGestured, alreadyRetried)
        log.append("dictate verify active=").append(active).append(" follow=").append(follow).append('\n')
        when (follow) {
            ClickPolicy.FollowUp.SUCCESS -> stopSession(prefs, "dictation started\n")
            ClickPolicy.FollowUp.GESTURE_TAP -> {
                alreadyGestured = true
                val picked = DictationMatcher.pickDictationButton(nodes.map { it.hint })
                val target = nodes.firstOrNull { it.hint.contentDescription == picked?.contentDescription && it.hint.left == picked.left }
                if (target != null) {
                    log.append("dictate verify: gesture tap ").append(
                        if (picked != null) DictationMatcher.describe(picked) else "none"
                    ).append('\n')
                    gestureTapNode(target.node)
                }
                ForegroundTracker.markDictationTapped()
                scheduleTick(prefs, AutoTapTiming.delayMs(AutoTapTiming.After.ACTION), replace = true)
            }
            ClickPolicy.FollowUp.RETRY_ONCE -> {
                alreadyRetried = true
                alreadyGestured = false
                phase = Phase.DICTATE
                scheduleTick(prefs, AutoTapTiming.delayMs(AutoTapTiming.After.ACTION), replace = true)
            }
            ClickPolicy.FollowUp.GIVE_UP -> {
                // Still yield briefly; the tap may have worked without a label change.
                ForegroundTracker.markDictationTapped()
                stopSession(prefs, "dictation tap sent\n")
            }
        }
        persistSessionLog(prefs)
    }

    private fun clickNode(prefs: Prefs, node: AccessibilityNodeInfo, then: Phase, verify: Boolean = true) {
        val clickable = clickableAncestor(node) ?: node
        session?.let { AutoTapPolicy.recordAction(it) }
        val ok = clickAccessibility(clickable)
        if (verify) clickedRow = true
        log.append("click ok=").append(ok).append('\n')
        lastTapAt = SystemClock.elapsedRealtime()
        persistSessionLog(prefs)
        if (verify) {
            alreadyGestured = false
            alreadyRetried = false
            phase = then
            scheduleTick(prefs, AutoTapTiming.delayMs(AutoTapTiming.After.ACTION), replace = true)
        }
    }

    private fun clickAccessibility(node: AccessibilityNodeInfo): Boolean {
        val clickable = if (node.isClickable) node else clickableAncestor(node) ?: node
        return clickable.performAction(AccessibilityNodeInfo.ACTION_CLICK)
    }

    private fun gestureTapNode(node: AccessibilityNodeInfo): Boolean {
        val bounds = Rect()
        node.getBoundsInScreen(bounds)
        val screen = screen()
        val point = ClickPolicy.safeTapPoint(bounds.left, bounds.top, bounds.right, bounds.bottom, screen)
            ?: return false
        log.append("gesture tap ").append(point.x).append(",").append(point.y).append('\n')
        return dispatchTap(point.x.toFloat(), point.y.toFloat())
    }

    private fun swipeScroller(scroller: AccessibilityNodeInfo?, forward: Boolean): Boolean {
        if (scroller == null) return false
        val bounds = Rect()
        scroller.getBoundsInScreen(bounds)
        val screen = screen()
        val safe = ClickPolicy.safeTapPoint(bounds.left, bounds.top, bounds.right, bounds.bottom, screen) ?: return false
        val x = safe.x.toFloat()
        val top = (bounds.top + (bounds.height() * 0.25f)).coerceAtLeast((screen.insetTop + 16).toFloat())
        val bot = (bounds.bottom - (bounds.height() * 0.25f)).coerceAtMost((screen.height - screen.insetBottom - 16).toFloat())
        if (bot - top < 80f) return false
        val (fromY, toY) = if (forward) bot to top else top to bot
        return dispatchSwipe(x, fromY, x, toY)
    }

    private fun dispatchTap(x: Float, y: Float): Boolean {
        val path = Path().apply { moveTo(x, y) }
        val stroke = GestureDescription.StrokeDescription(path, 0, 60)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        return dispatchGesture(gesture, null, null)
    }

    private fun dispatchSwipe(x1: Float, y1: Float, x2: Float, y2: Float): Boolean {
        val path = Path().apply {
            moveTo(x1, y1)
            lineTo(x2, y2)
        }
        val stroke = GestureDescription.StrokeDescription(path, 0, 280)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        return dispatchGesture(gesture, null, null)
    }

    private fun screen(): ClickPolicy.Screen {
        val wm = getSystemService(WINDOW_SERVICE) as WindowManager
        return if (Build.VERSION.SDK_INT >= 30) {
            val metrics = wm.currentWindowMetrics
            val insets = metrics.windowInsets.getInsets(WindowInsets.Type.systemBars())
            val b = metrics.bounds
            ClickPolicy.Screen(
                width = b.width(),
                height = b.height(),
                insetLeft = insets.left,
                insetTop = insets.top,
                insetRight = insets.right,
                insetBottom = insets.bottom,
            )
        } else {
            val dm = Resources.getSystem().displayMetrics
            val status = systemDimen("status_bar_height")
            val nav = systemDimen("navigation_bar_height")
            ClickPolicy.Screen(dm.widthPixels, dm.heightPixels, insetTop = status, insetBottom = nav)
        }
    }

    private fun systemDimen(name: String): Int {
        val id = resources.getIdentifier(name, "dimen", "android")
        return if (id > 0) resources.getDimensionPixelSize(id) else 0
    }

    private fun findRosterScroller(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        val q = ArrayDeque<AccessibilityNodeInfo>()
        q.add(root)
        while (q.isNotEmpty()) {
            val n = q.removeFirst()
            val id = n.viewIdResourceName.orEmpty()
            if (ScreenClassifier.isRosterId(id)) return n
            for (i in 0 until n.childCount) n.getChild(i)?.let { q.add(it) }
        }
        return null
    }

    private fun visibleRowFingerprint(root: AccessibilityNodeInfo): String {
        val scroller = findRosterScroller(root) ?: return ""
        val texts = mutableListOf<String>()
        val q = ArrayDeque<AccessibilityNodeInfo>()
        q.add(scroller)
        while (q.isNotEmpty()) {
            val n = q.removeFirst()
            val t = n.text?.toString()?.trim().orEmpty()
            if (t.isNotEmpty()) texts += PhraseMatcher.normalize(t)
            for (i in 0 until n.childCount) n.getChild(i)?.let { q.add(it) }
        }
        return texts.take(12).joinToString("|")
    }

    private data class PackedScreen(val node: AccessibilityNodeInfo, val hint: ScreenClassifier.Node)

    private fun collectScreenNodes(root: AccessibilityNodeInfo): List<PackedScreen> {
        val out = ArrayList<PackedScreen>()
        val deadline = SystemClock.elapsedRealtime() + MAX_WALK_MS
        data class Frame(val node: AccessibilityNodeInfo, val containerId: String)
        val q = ArrayDeque<Frame>()
        q.add(Frame(root, ""))
        while (q.isNotEmpty() && out.size < MAX_NODES && SystemClock.elapsedRealtime() < deadline) {
            val (n, parentContainer) = q.removeFirst()
            val id = n.viewIdResourceName.orEmpty()
            val container = if (ScreenClassifier.isRosterId(id)) id else parentContainer
            val bounds = Rect()
            n.getBoundsInScreen(bounds)
            val cls = n.className?.toString().orEmpty()
            out += PackedScreen(
                n,
                ScreenClassifier.Node(
                    text = n.text?.toString().orEmpty(),
                    contentDescription = n.contentDescription?.toString().orEmpty(),
                    hint = n.hintText?.toString().orEmpty(),
                    viewId = id,
                    className = cls,
                    clickable = n.isClickable,
                    editable = n.isEditable || cls.contains("EditText") || cls.contains("textfield", ignoreCase = true),
                    scrollable = n.isScrollable,
                    left = bounds.left,
                    top = bounds.top,
                    right = bounds.right,
                    bottom = bounds.bottom,
                    containerId = container,
                ),
            )
            val childContainer = if (ScreenClassifier.isRosterId(id)) id else parentContainer
            for (i in 0 until n.childCount) n.getChild(i)?.let { q.add(Frame(it, childContainer)) }
        }
        return out
    }

    private fun pickSidebar(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        val packed = collectDictationNodes(root)
        val hint = DictationMatcher.pickSidebarControl(packed.map { it.hint }) ?: return null
        return packed.firstOrNull { it.hint.contentDescription == hint.contentDescription && it.hint.left == hint.left }?.node
    }

    private data class Packed(val node: AccessibilityNodeInfo, val hint: DictationMatcher.Node)

    private fun collectDictationNodes(root: AccessibilityNodeInfo): List<Packed> {
        val out = ArrayList<Packed>()
        val deadline = SystemClock.elapsedRealtime() + MAX_WALK_MS
        val q = ArrayDeque<AccessibilityNodeInfo>()
        q.add(root)
        while (q.isNotEmpty() && out.size < MAX_NODES && SystemClock.elapsedRealtime() < deadline) {
            val n = q.removeFirst()
            val bounds = Rect()
            n.getBoundsInScreen(bounds)
            out += Packed(
                n,
                DictationMatcher.Node(
                    text = n.text?.toString().orEmpty(),
                    contentDescription = n.contentDescription?.toString().orEmpty(),
                    hint = n.hintText?.toString().orEmpty(),
                    viewId = n.viewIdResourceName.orEmpty(),
                    clickable = n.isClickable,
                    editable = n.isEditable,
                    left = bounds.left,
                    top = bounds.top,
                    right = bounds.right,
                    bottom = bounds.bottom,
                ),
            )
            for (i in 0 until n.childCount) n.getChild(i)?.let { q.add(it) }
        }
        return out
    }

    private fun snapshotNodes(): List<DictationMatcher.Node> {
        val root = rootInActiveWindow ?: return emptyList()
        return try {
            collectDictationNodes(root).map { it.hint }
        } finally {
            root.recycle()
        }
    }

    private fun clickableAncestor(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        var cur: AccessibilityNodeInfo? = node
        repeat(6) {
            val n = cur ?: return null
            if (n.isClickable) return n
            cur = n.parent
        }
        return node
    }

    companion object {
        private const val EVENT_COALESCE_MS = 150L
        private const val DICTATION_SCAN_MS = 500L
        private const val MAX_NODES = 1500
        /** A slow or busy Grok Bot tree must not hold the worker (and every later kick) hostage. */
        private const val MAX_WALK_MS = 800L

        @Volatile
        private var instance: AutoTapService? = null

        /** True if a live service took the kick. False means auto-tap is not running. */
        fun kick(): Boolean {
            val svc = instance ?: return false
            AutoTapHealth.onKickPosted(SystemClock.elapsedRealtime())
            return svc.handler.post { svc.onKick() }
        }

        fun isConnected(): Boolean = instance != null && AutoTapHealth.connected
    }
}
