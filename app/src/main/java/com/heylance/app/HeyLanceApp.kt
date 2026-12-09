package com.heylance.app

import android.app.Activity
import android.app.Application
import android.os.Bundle

class HeyLanceApp : Application() {
    override fun onCreate() {
        super.onCreate()
        ListeningController.ensureChannels(this)
        // 1.3 MB word list: keep it off the main thread so process start stays quick.
        Thread({ runCatching { Vocab.ensureLoaded(this) } }, "hey-lance-vocab").start()
        registerActivityLifecycleCallbacks(foregroundCallbacks)
        // Do not start the microphone service from Application. After boot or an
        // update it would be a background start, which Android strips of mic access.
    }

    companion object {
        @Volatile
        var startedActivities: Int = 0
            private set

        val isForeground: Boolean
            get() = startedActivities > 0

        private val foregroundCallbacks = object : ActivityLifecycleCallbacks {
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
            override fun onActivityStarted(activity: Activity) {
                startedActivities += 1
            }
            override fun onActivityResumed(activity: Activity) {}
            override fun onActivityPaused(activity: Activity) {}
            override fun onActivityStopped(activity: Activity) {
                startedActivities = (startedActivities - 1).coerceAtLeast(0)
            }
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
            override fun onActivityDestroyed(activity: Activity) {}
        }
    }
}
