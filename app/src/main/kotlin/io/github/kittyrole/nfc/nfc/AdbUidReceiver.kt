/*
 * SPDX-License-Identifier: MIT
 * Part of Kitty NFC-UID. See LICENSE.
 */
package io.github.kittyrole.nfc.nfc

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Sets the emulated UID from ADB (guarded by DUMP in the manifest, so shell-only).
 * `--es uid <hex>` emulates that UID; an empty or missing uid switches to random
 * mode (stops emulating so the phone uses its own random UID).
 * The result is logged under tag "KittyAdb" and returned as the broadcast result.
 */
class AdbUidReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val uid = intent.getStringExtra("uid")?.replace(Regex("[\\s:-]"), "")?.uppercase().orEmpty()
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val result = if (uid.isEmpty()) EmulationController.stop(context)
                else EmulationController.startUid(context, uid)
                val msg = (if (uid.isEmpty()) "random" else uid) + ": " + result
                Log.i("KittyAdb", msg)
                pending.setResult(if (result is EmulateResult.Success) 0 else 1, msg, null)
            } finally {
                pending.finish()
            }
        }
    }
}
