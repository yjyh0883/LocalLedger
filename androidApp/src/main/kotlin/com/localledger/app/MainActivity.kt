package com.localledger.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import com.localledger.data.db.DatabaseFactory

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Phase 1 bootstrap shell: verify shared KMP DatabaseFactory linkage on Android.
        val factory = DatabaseFactory(applicationContext)
        checkNotNull(factory)
    }
}
