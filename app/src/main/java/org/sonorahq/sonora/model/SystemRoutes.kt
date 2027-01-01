package org.sonorahq.sonora.model

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaRoute2Info
import android.media.MediaRoute2ProviderService
import android.media.MediaRouter2
import android.media.RouteDiscoveryPreference
import android.media.RoutingSessionInfo
import android.os.Build
import android.os.Bundle
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import java.util.UUID
import org.sonorahq.sonora.SonoraApplication
import org.sonorahq.sonora.core.DeviceRow
import org.sonorahq.sonora.core.PlaybackDeviceKind

/**
 * Puts the devices of the listener's Sonora account into the list of outputs Android opens from its media controls.
 * What the listener picks there moves the music, and music that moved in the app is shown there. [changed] is called
 * when [session] is another one.
 */
@RequiresApi(Build.VERSION_CODES.R)
class SystemRoutes(private val context: Context, private val app: AppModel, private val changed: () -> Unit) {
    /** Set up only once there are devices to look for. */
    private val router: MediaRouter2 by lazy {
        MediaRouter2.getInstance(context).also {
            it.registerTransferCallback(main, moved)
            it.setOnGetControllerHintsListener { if (asking) Bundle().apply { putBoolean(OWN, true) } else null }
        }
    }
    private val main = ContextCompat.getMainExecutor(context)
    private val name = context.packageName

    /**
     * What only the devices of this app can do. Up to Android 13 every app that knows a feature is told the names of the devices
     * with it, so it is another one each time the app starts.
     */
    private val feature = "$name.DEVICES.${UUID.randomUUID()}"

    /** What the router looks for now, or nothing while it does not look. */
    private var sought = emptyList<String>()

    /** The routes the system was told of last. */
    private var told = emptyList<MediaRoute2Info>()

    /** The device the system was asked to show, which it is asked for once. */
    private var asked: Long? = null

    /** Whether the app asks for a session right now, and not the listener. */
    private var asking = false

    /** Whether the music is being sent somewhere, until the list of devices says so too. */
    private var moving = false
    private var made = 0

    /** Whether the system may start [RouteService], which it does for the media controls of any app. */
    private val door = ComponentName(context, RouteService::class.java)
    private var opened = context.packageManager.getComponentEnabledSetting(door) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED

    /** The system's end, which is there while the system wants to know of the devices. */
    private var service: RouteService? = null

    /** The id of the playback on another device, as the system knows it. */
    var session: String? = null
        private set

    private val found = object : MediaRouter2.RouteCallback() {
        @Deprecated("Android 14 has another, and still calls this one")
        override fun onRoutesAdded(routes: List<MediaRoute2Info>) {
            // What was asked about a device the system had yet to hear of is lost.
            if (routes.any { it.row == asked?.toString() }) asked = null
            follow()
        }
    }

    private val moved: MediaRouter2.TransferCallback = object : MediaRouter2.TransferCallback() {
        /** The ones before are left for the app to end. */
        override fun onTransfer(oldController: MediaRouter2.RoutingController, newController: MediaRouter2.RoutingController) {
            oldController.release()
            // The system puts the name of the service before this id too, and may already know a newer session than this one.
            for (other in router.controllers) if (other.id.substringAfterLast(':') != session) other.release()
        }

        override fun onStop(controller: MediaRouter2.RoutingController) = follow()
    }

    /** The other devices the music can move to. */
    private val others: List<DeviceRow> get() = app.own.rows.filter { it.id != null && it.reachable }

    /** The other device that has the music or is about to, as far as the system is told of it. */
    private val target: DeviceRow?
        get() {
            val rows = app.own.rows
            val row = rows.firstOrNull { it.pending } ?: rows.firstOrNull { it.current && app.front }
            return row?.takeIf { it.id != null && it.reachable }
        }

    fun open(service: RouteService) {
        this.service = service
        told = emptyList()
        follow()
    }

    fun close(service: RouteService) {
        if (this.service !== service) return
        this.service = null
        end()
    }

    /** Tells the system what changed about the devices and the music on them. */
    fun follow() {
        if (moving) return
        admit()
        val target = target
        if (target?.id != asked) asked = null
        val routes = others.map(::route)
        if (routes != told) {
            told = routes
            service?.notifyRoutes(routes)
        }
        val session = session
        when {
            session == null -> if (target != null) ask(target)
            target == null -> {
                service?.notifySessionReleased(session)
                end()
            }
            else -> info(session, target).let { if (it != service?.getSessionInfo(session)) service?.notifySessionUpdated(it) }
        }
        seek()
    }

    /** Lets the system start the service once the listener has other devices, and not without Sonora Remote. */
    private fun admit() {
        val wanted = others.isNotEmpty() || opened && app.own.remote
        if (wanted == opened) return
        opened = wanted
        val state = if (wanted) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
        context.packageManager.setComponentEnabledSetting(door, state, PackageManager.DONT_KILL_APP)
    }

    private fun end() {
        if (session == null) return
        session = null
        changed()
    }

    /** Has the system show the music on [row], once it knows of that device. */
    private fun ask(row: DeviceRow) {
        // A session that is still on its way out would take the new one along.
        if (asked == row.id || router.controllers.size > 1) return
        val route = router.routes.firstOrNull { it.row == row.id.toString() } ?: return
        asked = row.id
        asking = true
        try {
            router.transferTo(route)
        } finally {
            asking = false
        }
    }

    /** Looks for the devices while there are some. The phone's own outputs are listed beside another device only when they are looked for too. */
    private fun seek() {
        val wanted = when {
            session != null -> listOf(feature, MediaRoute2Info.FEATURE_LIVE_AUDIO)
            others.isNotEmpty() -> listOf(feature)
            else -> emptyList()
        }
        if (wanted == sought) return
        sought = wanted
        if (wanted.isEmpty()) return router.unregisterRouteCallback(found)
        router.registerRouteCallback(main, found, RouteDiscoveryPreference.Builder(wanted, false).build())
    }

    /** Starts a session on the device [id] for [owner], and moves the music there unless it is there already. */
    fun create(request: Long, owner: String, id: String, hints: Bundle?) {
        val service = service ?: return
        val row = others.firstOrNull { it.id.toString() == id }
        if (owner != name) return service.notifyRequestFailed(request, MediaRoute2ProviderService.REASON_REJECTED)
        if (row == null) return service.notifyRequestFailed(request, MediaRoute2ProviderService.REASON_ROUTE_NOT_AVAILABLE)
        // The music may have left again since the app asked, and is not to go back for that.
        val late = hints?.getBoolean(OWN) == true && (session != null || target?.id != row.id)
        if (late) return service.notifyRequestFailed(request, MediaRoute2ProviderService.REASON_ROUTE_NOT_AVAILABLE)
        asked = null
        val session = "sonora-${++made}"
        this.session = session
        service.notifySessionCreated(request, info(session, row))
        move(row.id)
        changed()
        follow()
    }

    /** Moves the music of the session on to the device [id]. */
    fun transfer(id: String) {
        others.firstOrNull { it.id.toString() == id }?.let { move(it.id) }
    }

    /** Ends the session [id], and brings the music back unless another session has it. */
    fun release(id: String) {
        service?.notifySessionReleased(id)
        if (id != session) return
        if (target != null) move(null)
        end()
    }

    fun volume(percent: Int) {
        if (target != null) app.player.setAwayVolume(percent)
    }

    private fun move(id: Long?) {
        if (target?.id == id) return
        moving = true
        try {
            app.player.choose(id)
        } finally {
            moving = false
        }
        app.own.look()
    }

    private fun route(row: DeviceRow): MediaRoute2Info {
        val state = when {
            row.pending -> MediaRoute2Info.CONNECTION_STATE_CONNECTING
            row.current -> MediaRoute2Info.CONNECTION_STATE_CONNECTED
            else -> MediaRoute2Info.CONNECTION_STATE_DISCONNECTED
        }
        val route = MediaRoute2Info.Builder(row.id.toString(), row.name).addFeature(feature).setConnectionState(state)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) route.setVisibilityRestricted(setOf(name)).setType(row.kind.type)
        val volume = heard(row) ?: return route.build()
        return route.setVolumeHandling(MediaRoute2Info.PLAYBACK_VOLUME_VARIABLE).setVolumeMax(100).setVolume(volume).build()
    }

    private fun info(id: String, row: DeviceRow): RoutingSessionInfo {
        val info = RoutingSessionInfo.Builder(id, name).setName(row.name).addSelectedRoute(row.id.toString())
        for (other in others) if (other.id != row.id) info.addTransferableRoute(other.id.toString())
        val volume = heard(row) ?: return info.build()
        return info.setVolumeHandling(MediaRoute2Info.PLAYBACK_VOLUME_VARIABLE).setVolumeMax(100).setVolume(volume).build()
    }

    /** How loud [row] plays in percent, if it has the music and its volume can be set. */
    private fun heard(row: DeviceRow): Int? = app.player.away?.volume?.toInt()?.takeIf { row.current }
}

/** Marks a session the app asked for itself. */
private const val OWN = "own"

/** The device a route stands for. The system puts the name of the service before the id. */
private val MediaRoute2Info.row: String
    @RequiresApi(Build.VERSION_CODES.R)
    get() = id.substringAfterLast(':')

/** What Android draws for a device of this kind, which it tells apart since Android 14 and better since 15. */
private val PlaybackDeviceKind.type: Int
    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    get() = when {
        this == PlaybackDeviceKind.TV -> MediaRoute2Info.TYPE_REMOTE_TV
        this == PlaybackDeviceKind.SPEAKER -> MediaRoute2Info.TYPE_REMOTE_SPEAKER
        Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM -> MediaRoute2Info.TYPE_UNKNOWN
        this == PlaybackDeviceKind.COMPUTER -> MediaRoute2Info.TYPE_REMOTE_COMPUTER
        this == PlaybackDeviceKind.PHONE -> MediaRoute2Info.TYPE_REMOTE_SMARTPHONE
        this == PlaybackDeviceKind.TABLET -> MediaRoute2Info.TYPE_REMOTE_TABLET
        else -> MediaRoute2Info.TYPE_UNKNOWN
    }

/** Answers the system about the devices of the Sonora account. Only the system may bind to it, which the manifest sees to. */
@RequiresApi(Build.VERSION_CODES.R)
class RouteService : MediaRoute2ProviderService() {
    private val routes: SystemRoutes? get() = (application as SonoraApplication).media.routes

    override fun onCreate() {
        super.onCreate()
        routes?.open(this)
    }

    override fun onDestroy() {
        routes?.close(this)
        super.onDestroy()
    }

    override fun onCreateSession(requestId: Long, packageName: String, routeId: String, sessionHints: Bundle?) {
        routes?.create(requestId, packageName, routeId, sessionHints)
    }

    override fun onReleaseSession(requestId: Long, sessionId: String) {
        routes?.release(sessionId)
    }

    override fun onTransferToRoute(requestId: Long, sessionId: String, routeId: String) {
        routes?.transfer(routeId)
    }

    override fun onSetSessionVolume(requestId: Long, sessionId: String, volume: Int) {
        routes?.volume(volume)
    }

    override fun onSetRouteVolume(requestId: Long, routeId: String, volume: Int) {
        routes?.volume(volume)
    }

    /** The music plays on one device at a time, so none can join another. */
    override fun onSelectRoute(requestId: Long, sessionId: String, routeId: String) = notifyRequestFailed(requestId, REASON_INVALID_COMMAND)

    override fun onDeselectRoute(requestId: Long, sessionId: String, routeId: String) = notifyRequestFailed(requestId, REASON_INVALID_COMMAND)
}
