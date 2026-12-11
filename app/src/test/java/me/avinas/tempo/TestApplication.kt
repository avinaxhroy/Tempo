package me.avinas.tempo

import android.app.Application
import androidx.work.Configuration

class TestApplication : Application(), Configuration.Provider {
    override val workManagerConfiguration: Configuration = Configuration.Builder().build()
}
