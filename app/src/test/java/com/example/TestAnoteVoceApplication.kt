package com.example

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import androidx.room.ExperimentalRoomApi
import androidx.room.MultiInstanceInvalidationService
import org.robolectric.Robolectric
import org.robolectric.Shadows

class TestAnoteVoceApplication : Application() {

    @OptIn(ExperimentalRoomApi::class)
    override fun onCreate() {
        super.onCreate()
        val service = Robolectric.buildService(MultiInstanceInvalidationService::class.java)
            .create()
            .get()
        val intent = Intent(this, MultiInstanceInvalidationService::class.java)
        val binder = service.onBind(intent)
        val component = ComponentName(this, MultiInstanceInvalidationService::class.java)
        Shadows.shadowOf(this).setComponentNameAndServiceForBindService(component, binder)
    }
}
