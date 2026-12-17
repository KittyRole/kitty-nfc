/*
 * SPDX-License-Identifier: MIT
 * Part of Kitty NFC-UID. See LICENSE.
 *
 * Vendor-NCI fallback adapted from the open-source PixelCardEmulator project.
 * See README "Credits".
 */
package io.github.kittyrole.nfc.nfc

import android.content.Context
import android.nfc.NfcAdapter
import android.util.Log
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

private const val TAG = "RawNciEmulator"

// NCI constants.
private const val MT_COMMAND = 1
private const val CORE_GROUP = 0x0
private const val CORE_SET_CONFIG = 0x02
private const val CORE_GET_CONFIG = 0x03
private const val NFCC_CONFIG_CONTROL = 0x85
private const val LA_BIT_FRAME_SDD = 0x30
private const val LA_PLATFORM_CONFIG = 0x31
private const val LA_SEL_INFO = 0x32
private const val LA_NFCID1 = 0x33

private const val PREFS = "raw_nci_state"
// v2 stores SET_CONFIG-ready params (count + TLVs). The old key held the raw
// GET_CONFIG response, whose leading status byte made the restore a no-op.
private const val KEY_SNAPSHOT = "original_configuration_v2"
private const val KEY_SNAPSHOT_LEGACY = "original_configuration"

/**
 * Best-effort vendor-NCI route. Writes the listen-mode-A parameters (notably
 * LA_NFCID1, the UID) directly to the NFC controller, taking a snapshot of the
 * previous values so [stop] can restore them.
 *
 * All platform access is reflective and fully guarded; if the vendor NCI API is
 * absent or blocked, methods return [EmulateResult.Failure] rather than crash.
 */
class RawNciEmulator(private val context: Context) {

    private val prefs by lazy { context.getSharedPreferences(PREFS, Context.MODE_PRIVATE) }

    fun start(nfc: NfcAdapter, uid: ByteArray, profile: RawProfile): EmulateResult {
        return try {
            val transport = Transport.create(nfc) ?: return EmulateResult.Failure("no_vendor_nci")

            // Snapshot current listen-A config so we can restore it on stop.
            val ids = intArrayOf(
                LA_BIT_FRAME_SDD, LA_PLATFORM_CONFIG, LA_SEL_INFO, LA_NFCID1,
            )
            // Only the first start captures it: when switching cards the controller
            // already holds an emulated UID, which must not become the "original".
            if (!prefs.contains(KEY_SNAPSHOT)) {
                // GET_CONFIG response = [status, count, TLVs...]; keep count + TLVs.
                val snapshot = transport.getConfig(ids)
                if (snapshot != null && snapshot.size >= 2 && snapshot[0].toInt() == 0x00) {
                    prefs.edit().putString(KEY_SNAPSHOT, snapshot.copyOfRange(1, snapshot.size).toHex()).apply()
                }
            }

            // Pause RF discovery while we reconfigure, if the OEM extension allows.
            PollingControl.pause(nfc)
            try {
                val tlv = buildSetConfig(
                    listOf(
                        byteArrayOf(NFCC_CONFIG_CONTROL.toByte(), 0x01, 0x00),
                        byteArrayOf(LA_BIT_FRAME_SDD.toByte(), 0x01, profile.bitFrameSdd.toByte()),
                        byteArrayOf(LA_PLATFORM_CONFIG.toByte(), 0x01, profile.platformConfig.toByte()),
                        byteArrayOf(LA_SEL_INFO.toByte(), 0x01, profile.selInfo.toByte()),
                        tlv(LA_NFCID1, uid),
                    ),
                )
                val ok = transport.sendCommand(CORE_SET_CONFIG, tlv)
                if (!ok) return EmulateResult.Failure("set_config_failed")
            } finally {
                PollingControl.resume(nfc)
            }
            EmulateResult.Success
        } catch (t: Throwable) {
            Log.w(TAG, "raw NCI start failed", t)
            EmulateResult.Failure("raw_nci_exception")
        }
    }

    fun stop(nfc: NfcAdapter): EmulateResult {
        return try {
            val transport = Transport.create(nfc) ?: return EmulateResult.Success
            val snapHex = prefs.getString(KEY_SNAPSHOT, null)
            Log.i(TAG, "stop: snapshot=${snapHex ?: "none"}")
            PollingControl.pause(nfc)
            try {
                val restored = snapHex != null &&
                    transport.sendCommand(CORE_SET_CONFIG, snapHex.fromHex())
                // Always clear NFCC_CONFIG_CONTROL and fall back to a zero-length
                // NFCID1, which makes the controller generate a random UID again.
                val reset = buildSetConfig(
                    buildList {
                        add(byteArrayOf(NFCC_CONFIG_CONTROL.toByte(), 0x01, 0x00))
                        if (!restored) add(tlv(LA_NFCID1, ByteArray(0)))
                    },
                )
                val ok = transport.sendCommand(CORE_SET_CONFIG, reset)
                prefs.edit().remove(KEY_SNAPSHOT).remove(KEY_SNAPSHOT_LEGACY).apply()
                if (!ok && !restored) return EmulateResult.Failure("reset_failed")
            } finally {
                PollingControl.resume(nfc)
            }
            EmulateResult.Success
        } catch (t: Throwable) {
            Log.w(TAG, "raw NCI stop failed", t)
            EmulateResult.Failure("raw_nci_exception")
        }
    }

    // ---- NCI payload helpers ---------------------------------------------

    private fun tlv(id: Int, value: ByteArray): ByteArray =
        byteArrayOf(id.toByte(), value.size.toByte()) + value

    /** Prefix the parameter TLVs with the parameter count (SET_CONFIG format). */
    private fun buildSetConfig(params: List<ByteArray>): ByteArray {
        val body = params.reduce { a, b -> a + b }
        return byteArrayOf(params.size.toByte()) + body
    }

    /**
     * Reflective wrapper over the vendor-NCI send/receive API on [NfcAdapter].
     */
    private class Transport private constructor(
        private val nfc: NfcAdapter,
        private val sendMethod: Method,
        private val registerMethod: Method,
        private val unregisterMethod: Method,
        private val callbackClass: Class<*>,
    ) {
        private val executor = Executors.newSingleThreadExecutor()

        /** Send a CORE command and wait briefly for a matching response. */
        fun sendCommand(oid: Int, payload: ByteArray): Boolean {
            val response = AtomicReference<ByteArray?>()
            val latch = java.util.concurrent.CountDownLatch(1)
            val callback = makeCallback(oid, response, latch)
            return try {
                registerMethod.invoke(nfc, executor, callback)
                sendMethod.invoke(nfc, MT_COMMAND, CORE_GROUP, oid, payload)
                latch.await(4, TimeUnit.SECONDS)
                // Response byte 0 is the NCI status (0x00 == OK) when present.
                val r = response.get()
                Log.i(TAG, "cmd oid=$oid sent=${payload.toHex()} resp=${r?.toHex() ?: "timeout"}")
                r == null || r.isEmpty() || r[0].toInt() == 0x00
            } catch (t: Throwable) {
                Log.w(TAG, "sendCommand($oid) failed", t)
                false
            } finally {
                runCatching { unregisterMethod.invoke(nfc, callback) }
            }
        }

        /** Issue CORE_GET_CONFIG for [ids]; return the raw response payload. */
        fun getConfig(ids: IntArray): ByteArray? {
            val response = AtomicReference<ByteArray?>()
            val latch = java.util.concurrent.CountDownLatch(1)
            val callback = makeCallback(CORE_GET_CONFIG, response, latch)
            return try {
                val payload = byteArrayOf(ids.size.toByte()) + ids.map { it.toByte() }.toByteArray()
                registerMethod.invoke(nfc, executor, callback)
                sendMethod.invoke(nfc, MT_COMMAND, CORE_GROUP, CORE_GET_CONFIG, payload)
                latch.await(4, TimeUnit.SECONDS)
                response.get().also { Log.i(TAG, "getConfig resp=${it?.toHex() ?: "timeout"}") }
            } catch (t: Throwable) {
                Log.w(TAG, "getConfig failed", t)
                null
            } finally {
                runCatching { unregisterMethod.invoke(nfc, callback) }
            }
        }

        private fun makeCallback(
            wantOid: Int,
            sink: AtomicReference<ByteArray?>,
            latch: java.util.concurrent.CountDownLatch,
        ): Any = Proxy.newProxyInstance(
            callbackClass.classLoader, arrayOf(callbackClass),
        ) { proxy, method, args ->
            // The framework stores callbacks in a HashMap, so Object methods must
            // behave; a null from here would NPE when it unboxes hashCode().
            when (method.name) {
                "hashCode" -> return@newProxyInstance System.identityHashCode(proxy)
                "equals" -> return@newProxyInstance proxy === args?.getOrNull(0)
                "toString" -> return@newProxyInstance "VendorNciCallbackProxy"
            }
            // onVendorNciResponse(int gid, int oid, byte[] payload)
            if (method.name == "onVendorNciResponse" && args != null && args.size >= 3) {
                val oid = (args[1] as? Int) ?: -1
                val payload = args[2] as? ByteArray
                if (oid == wantOid) {
                    sink.set(payload)
                    latch.countDown()
                }
            }
            null
        }

        companion object {
            fun create(nfc: NfcAdapter): Transport? {
                return try {
                    val callbackClass = Class.forName("android.nfc.NfcAdapter\$NfcVendorNciCallback")
                    val send = NfcUidEmulator.findMethod(
                        NfcAdapter::class.java, "sendVendorNciMessage",
                        Int::class.javaPrimitiveType!!, Int::class.javaPrimitiveType!!,
                        Int::class.javaPrimitiveType!!, ByteArray::class.java,
                    ) ?: return null
                    val register = NfcUidEmulator.findMethod(
                        NfcAdapter::class.java, "registerNfcVendorNciCallback",
                        java.util.concurrent.Executor::class.java, callbackClass,
                    ) ?: return null
                    val unregister = NfcUidEmulator.findMethod(
                        NfcAdapter::class.java, "unregisterNfcVendorNciCallback", callbackClass,
                    ) ?: return null
                    Transport(nfc, send, register, unregister, callbackClass)
                } catch (t: Throwable) {
                    Log.i(TAG, "vendor NCI transport unavailable: ${t.message}")
                    null
                }
            }
        }
    }

    /** Pause/resume RF discovery through the OEM extension, if available. */
    private object PollingControl {
        fun pause(nfc: NfcAdapter) = toggle(nfc, "pausePolling", 40_000L)
        fun resume(nfc: NfcAdapter) = toggle(nfc, "resumePolling", null)

        private fun toggle(nfc: NfcAdapter, name: String, arg: Long?) {
            runCatching {
                val ext = NfcUidEmulator.findMethod(NfcAdapter::class.java, "getNfcOemExtension")
                    ?.invoke(nfc) ?: return
                if (arg != null) {
                    NfcUidEmulator.findMethod(ext.javaClass, name, Long::class.javaPrimitiveType!!)
                        ?.invoke(ext, arg)
                } else {
                    NfcUidEmulator.findMethod(ext.javaClass, name)?.invoke(ext)
                }
            }
        }
    }
}

private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }

private fun String.fromHex(): ByteArray =
    ByteArray(length / 2) { substring(it * 2, it * 2 + 2).toInt(16).toByte() }
