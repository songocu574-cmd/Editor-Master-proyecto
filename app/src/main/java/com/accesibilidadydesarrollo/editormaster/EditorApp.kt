package com.accesibilidadydesarrollo.editormaster

import android.app.Application

class EditorApp : Application() {
    override fun onCreate() {
        super.onCreate()
        App.ctx = this
        Work.cleanOld()
        ensureReleaseChannel(this)
        UpdateNotificationSchedule.ensureScheduled(this)
    }
}
