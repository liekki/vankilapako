package net.muhku.vankilapako

import android.app.Application
import net.muhku.vankilapako.push.FirebasePhone

class VankilapakoApp : Application() {
    override fun onCreate() {
        super.onCreate()
        FirebasePhone.setUp(this)
    }
}
