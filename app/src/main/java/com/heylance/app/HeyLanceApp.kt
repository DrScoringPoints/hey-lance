package com.heylance.app

import android.app.Application

class HeyLanceApp : Application() {
    override fun onCreate() {
        super.onCreate()
        ListeningController.ensureChannels(this)
        Vocab.ensureLoaded(this)
        // Do not start the microphone service from Application. After boot or an
        // update it would be a background start, which Android strips of mic access.
    }
}
