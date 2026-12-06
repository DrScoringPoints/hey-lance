package com.heylance.app

import android.accessibilityservice.AccessibilityService
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import java.util.ArrayDeque

class AutoTapService : AccessibilityService() {

    private val handler = Handler(Looper.getMainLooper())
    private var lastTapAt = 0L
    private var pressedBack = false
    private var currentTarget: String? = null
    private var session: AutoTapPolicy.Session? = null

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.packageName?.toString() != GrokLauncher.GROK_PACKAGE) return
        val prefs = Prefs(this)
        val target = prefs.autoTapTarget() ?: return
        val name = target.first
        val label = target.second
        if (currentTarget != name) {
            currentTarget = name
            pressedBack = false
            session = AutoTapPolicy.Session(SystemClock.elapsedRealtime())
        }
        if (session == null) session = AutoTapPolicy.Session(SystemClock.elapsedRealtime())
        if (SystemClock.elapsedRealtime() - lastTapAt < 2500) return
        handler.removeCallbacksAndMessages(null)
        handler.postDelayed({ tryTap(prefs, name, label) }, 200)
    }

    override fun onInterrupt() {}

    private fun stopSession(prefs: Prefs, log: String) {
        handler.removeCallbacksAndMessages(null)
        prefs.writeAutoTapLog(log)
        prefs.clearAutoTapTarget()
        currentTarget = null
        session = null
        pressedBack = false
    }

    private fun tryTap(prefs: Prefs, name: String, label: String) {
        val root = rootInActiveWindow
        val pkg = root?.packageName?.toString()
        val sess = session ?: AutoTapPolicy.Session(SystemClock.elapsedRealtime()).also { session = it }
        val decision = AutoTapPolicy.decide(sess, SystemClock.elapsedRealtime(), pkg)
        if (decision != AutoTapPolicy.Action.PROCEED) {
            val why = if (decision == AutoTapPolicy.Action.STOP_NOT_GROK) {
                "window is not Grok; stop"
            } else {
                "retry cap; stop"
            }
            stopSession(prefs, "target=$name pkg=$pkg $why\n")
            root?.recycle()
            return
        }
        if (root == null) return
        try {
            val log = StringBuilder()
            log.append("target=").append(name).append(" label=").append(label)
                .append(" pkg=").append(pkg).append(" attempt=").append(sess.attempts).append('\n')
            if (isLikelyChat(root) && !rowVisible(root, name, label)) {
                log.append("in-chat, name not visible\n")
                if (!pressedBack) {
                    pressedBack = true
                    log.append("press BACK, wait 1.5s\n")
                    prefs.writeAutoTapLog(log.toString())
                    performGlobalAction(GLOBAL_ACTION_BACK)
                    handler.postDelayed({ tryTap(prefs, name, label) }, 1500)
                } else {
                    log.append("already pressed BACK; stop\n")
                    stopSession(prefs, log.toString())
                }
                return
            }
            val row = findRow(root, name, label)
            if (row != null) {
                val clickable = clickableAncestor(row)
                log.append("found row, click=").append(clickable != null).append('\n')
                if (clickable != null && clickable.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                    lastTapAt = SystemClock.elapsedRealtime()
                    log.append("tapped once\n")
                    stopSession(prefs, log.toString())
                    return
                }
            }
            val scroller = findScroller(root)
            if (scroller != null) {
                log.append("scrolling home-roster\n")
                prefs.writeAutoTapLog(log.toString())
                scroller.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
                handler.postDelayed({ tryTap(prefs, name, label) }, 350)
                return
            }
            log.append("no match and no scroller; stop\n")
            stopSession(prefs, log.toString())
        } finally {
            root.recycle()
        }
    }

    private fun isLikelyChat(root: AccessibilityNodeInfo): Boolean {
        val q = ArrayDeque<AccessibilityNodeInfo>()
        q.add(root)
        var hasEdit = false
        var hasRoster = false
        while (q.isNotEmpty()) {
            val n = q.removeFirst()
            val cls = n.className?.toString().orEmpty()
            val id = n.viewIdResourceName.orEmpty()
            if (id.contains("home-roster-scroll")) hasRoster = true
            if (n.isEditable || cls.contains("EditText") || cls.contains("textfield", true)) hasEdit = true
            for (i in 0 until n.childCount) n.getChild(i)?.let { q.add(it) }
        }
        return hasEdit && !hasRoster
    }

    private fun rowVisible(root: AccessibilityNodeInfo, name: String, label: String): Boolean =
        findRow(root, name, label) != null

    private fun findRow(root: AccessibilityNodeInfo, name: String, label: String): AccessibilityNodeInfo? {
        val q = ArrayDeque<AccessibilityNodeInfo>()
        q.add(root)
        var best: AccessibilityNodeInfo? = null
        while (q.isNotEmpty()) {
            val n = q.removeFirst()
            if (matches(n, name, label)) {
                best = n
                break
            }
            for (i in 0 until n.childCount) n.getChild(i)?.let { q.add(it) }
        }
        return best
    }

    private fun matches(n: AccessibilityNodeInfo, name: String, label: String): Boolean {
        val texts = listOfNotNull(n.text?.toString(), n.contentDescription?.toString(), n.hintText?.toString())
        return texts.any { AutoTapMatcher.matches(it, name, label) }
    }

    private fun findScroller(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        val q = ArrayDeque<AccessibilityNodeInfo>()
        q.add(root)
        var fallback: AccessibilityNodeInfo? = null
        while (q.isNotEmpty()) {
            val n = q.removeFirst()
            val id = n.viewIdResourceName.orEmpty()
            if (id.contains("home-roster-scroll")) return n
            if (n.isScrollable) fallback = n
            for (i in 0 until n.childCount) n.getChild(i)?.let { q.add(it) }
        }
        return fallback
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
}
