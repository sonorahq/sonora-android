package org.sonorahq.sonora.model

import android.os.Build
import java.lang.ref.Reference

/**
 * Keeps [held] from being collected before this call. The generated bindings need it while the core
 * takes a handle, and Android 8 has no call of its own for that.
 */
fun keepReachable(held: Any) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) Reference.reachabilityFence(held) else synchronized(held) {}
}
