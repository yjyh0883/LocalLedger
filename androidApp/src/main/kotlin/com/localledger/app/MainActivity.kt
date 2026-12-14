package com.localledger.app

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import com.localledger.data.db.DatabaseFactory
import com.localledger.data.db.LedgerRepository
import com.localledger.ui.LocalLedgerApp
import com.localledger.ui.state.LedgerController

class MainActivity : FragmentActivity() {
    private lateinit var bridge: AndroidPlatformBridge
    private lateinit var controller: LedgerController
    private var lastBackgroundedMs: Long = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val db = DatabaseFactory(applicationContext).build()
        val repository = LedgerRepository(db)
        bridge = AndroidPlatformBridge(this)
        controller = LedgerController(
            repository = repository,
            bridge = bridge,
            scope = lifecycleScope
        )

        setContent {
            LocalLedgerApp(controller = controller)
        }
    }

    override fun onStart() {
        super.onStart()
        if (lastBackgroundedMs > 0L && (System.currentTimeMillis() - lastBackgroundedMs) > 60_000L) {
            controller.lockIfNeeded()
        }
        lastBackgroundedMs = 0L
    }

    override fun onStop() {
        super.onStop()
        lastBackgroundedMs = System.currentTimeMillis()
    }

    override fun onDestroy() {
        bridge.release()
        super.onDestroy()
    }
}
