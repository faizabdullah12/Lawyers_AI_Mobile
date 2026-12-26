package app.project.aplkelompok

import android.app.Application

class LawyersApp : Application() {
    override fun onCreate() {
        super.onCreate()
        AppPrefs.applyTheme(this)   // default gelap, sama seperti web
        SupabaseRest.init(this)
    }
}