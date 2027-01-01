package org.sonorahq.sonora.model

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Process
import androidx.annotation.OptIn
import androidx.core.app.NotificationManagerCompat
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaSession
import java.security.MessageDigest

/**
 * Google's apps that browse and control a player without a permission of the system, with the SHA-256 of
 * the certificates their releases are signed with. They are the release keys of `allowed_media_browser_callers.xml`
 * in Google's own sample player, https://github.com/android/uamp.
 */
private val Known = mapOf(
    // Android Auto, before and after its key was changed.
    "com.google.android.projection.gearhead" to listOf(
        "fdb00c43dbde8b51cb312aa81d3b5fa17713adb94b28f598d77f8eb89daceedf",
        "1ca8dcc0bed3cbd872d2cb791200c0292ca9975768a82d676b8b424fb65b5295",
    ),
    // Wear OS.
    "com.google.android.wearable.app" to listOf("85cd5973541be6f477d847a0bcc6aa2527684b819cd5968529664cb07157b6fe"),
    // Google, with the assistant.
    "com.google.android.googlequicksearchbox" to listOf("f0fd6c5b410f25cb25c3b53346c8972fae30f8ee7411df910480ad6b2d60db83"),
    // The assistant of a car that runs Android itself.
    "com.google.android.carassistant" to listOf("74b6fbf710e8d90d44d340125889b42306a62c4379d0e5a66220e3a68abf90e2"),
)

/**
 * Tells the apps that may browse and control the playback from the rest. The playback service has to be
 * open to other apps for cars and watches to find it, so any app on the phone can ask.
 */
@OptIn(UnstableApi::class)
class Callers(private val context: Context) {
    private val packages = context.packageManager

    /**
     * Whether [caller] is Sonora itself, the system, an app the listener lets read notifications or one of
     * the [Known] apps.
     */
    fun admits(caller: MediaSession.ControllerInfo): Boolean {
        if (caller.uid == Process.myUid()) return true
        // Before Android 9 a session is not told who pressed its button. Only the system and admitted apps can reach it there.
        if (caller.uid < 0) return Build.VERSION.SDK_INT < Build.VERSION_CODES.P
        if (context.checkPermission(Manifest.permission.MEDIA_CONTENT_CONTROL, -1, caller.uid) == PackageManager.PERMISSION_GRANTED) return true
        // A caller names its own package, so that has to be one of its user id. An app that bound to the service is always visible.
        val own = packages.getPackagesForUid(caller.uid) ?: return caller.isTrusted
        if (caller.packageName !in own) return false
        return caller.isTrusted ||
            packages.checkSignatures(caller.uid, Process.SYSTEM_UID) == PackageManager.SIGNATURE_MATCH ||
            Known[caller.packageName].orEmpty().any { signed(caller.packageName, it) }
    }

    /**
     * The same for the app [name], which the system says started a screen of Sonora. An app the phone hides
     * from Sonora is not admitted.
     */
    fun admits(name: String): Boolean =
        name == context.packageName ||
            packages.checkPermission(Manifest.permission.MEDIA_CONTENT_CONTROL, name) == PackageManager.PERMISSION_GRANTED ||
            packages.checkSignatures(name, "android") == PackageManager.SIGNATURE_MATCH ||
            name in NotificationManagerCompat.getEnabledListenerPackages(context) ||
            Known[name].orEmpty().any { signed(name, it) }

    /** Whether the app [name] is signed with the certificate [digest] names. */
    @SuppressLint("PackageManagerGetSignatures")
    @kotlin.OptIn(ExperimentalStdlibApi::class)
    private fun signed(name: String, digest: String): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            return packages.hasSigningCertificate(name, digest.hexToByteArray(), PackageManager.CERT_INPUT_SHA256)
        }
        @Suppress("DEPRECATION")
        val signature = packages.getPackageInfo(name, PackageManager.GET_SIGNATURES).signatures?.singleOrNull() ?: return false
        return MessageDigest.getInstance("SHA-256").digest(signature.toByteArray()).toHexString() == digest
    }
}
