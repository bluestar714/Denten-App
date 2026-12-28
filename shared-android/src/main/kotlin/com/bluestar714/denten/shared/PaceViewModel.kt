package com.bluestar714.denten.shared

import android.Manifest
import android.annotation.SuppressLint
import android.app.Application
import android.content.pm.PackageManager
import android.location.Location
import android.os.Looper
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import denten.*
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class UiState(
    val stop: Stop? = null,
    val settings: WalkSettings = WalkSettings(),
    val hasPermission: Boolean = false,
    /** 現在地(緯度・経度) */
    val here: Pair<Double, Double>? = null,
    val info: LineInfo? = null,
    val snapshot: Snapshot = Snapshot(0),
) {
    val now get() = snapshot.now
    val trains get() = snapshot.trains
    val plan get() = snapshot.plan
    val live get() = snapshot.live
    val currentKmh get() = snapshot.currentKmh
    val averageKmh get() = snapshot.averageKmh
    val pinned get() = snapshot.pinned
    val problem get() = snapshot.problem
    val route get() = snapshot.route
}

/** 測位と通信を担当する。計算と判定は core の Session に任せる。 */
class PaceViewModel(app: Application) : AndroidViewModel(app) {
    val repo = Repository(app)
    private val _state = MutableStateFlow(UiState(stop = repo.stop, settings = repo.settings))
    val state: StateFlow<UiState> = _state.asStateFlow()

    private val compass = Compass(app)
    val heading: StateFlow<Heading?> = compass.heading
    private val location = LocationServices.getFusedLocationProviderClient(app)
    private var session: Session? = repo.stop?.let(::Session)
    private var fix: Location? = null
    private var jobs: List<Job> = emptyList()

    private val callback = object : LocationCallback() {
        override fun onLocationResult(result: LocationResult) {
            for (l in result.locations) {
                fix = l
                compass.onLocation(l)
                session?.addFix(
                    l.elapsedRealtimeNanos / 1e9, l.latitude, l.longitude,
                    if (l.hasAccuracy()) l.accuracy.toDouble() else 30.0,
                    if (l.hasSpeed()) l.speed.toDouble() else null,
                )
            }
            refresh()
        }
    }

    private fun elapsed() = SystemClock.elapsedRealtimeNanos() / 1e9

    fun permitted() =
        getApplication<Application>().checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    /** 画面が見えている間だけ、測位と通信を行う。 */
    @SuppressLint("MissingPermission")
    fun start() {
        stop()
        if (permitted()) {
            val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 2000).setMinUpdateIntervalMillis(1000).build()
            location.requestLocationUpdates(request, callback, Looper.getMainLooper())
        }
        compass.start()
        repo.purgeIfExpired()
        jobs = listOf(
            viewModelScope.launch { loadNetwork() },
            viewModelScope.launch { while (true) { refresh(); delay(1000) } },
            viewModelScope.launch { while (true) { updateTimetable(); delay(60_000) } },
            viewModelScope.launch { while (true) { updateDelays(); delay(60_000) } },
            viewModelScope.launch { while (true) { updateInfo(); delay(120_000) } },
        )
    }

    fun stop() {
        jobs.forEach { it.cancel() }
        jobs = emptyList()
        location.removeLocationUpdates(callback)
        compass.stop()
    }

    override fun onCleared() = stop()

    private suspend fun loadNetwork() {
        val s = session ?: return
        if (s.network == null) s.network = repo.network(s.stop)
    }

    private suspend fun updateTimetable() {
        val s = session ?: return
        val today = serviceDate(repo.now())
        val allowed = repo.odptAllowed()
        if (!allowed) repo.purgeIfExpired()
        if (!s.needsTimetable(today, allowed)) return
        var error: String? = null
        val odpt = if (!allowed) null else try {
            repo.odptTimetable(s.stop, today)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = (e as? IOException)?.message ?: "データを読み取れません"
            null
        }
        s.setTimetable(today, odpt, repo.localTimetable(s.stop, today), error)
        refresh()
    }

    private suspend fun updateDelays() {
        val s = session ?: return
        if (!repo.odptAllowed()) return
        s.setDelays(quietly { repo.delays(s.stop) } ?: return, elapsed())
        refresh()
    }

    private suspend fun updateInfo() {
        val s = session ?: return
        val info = if (repo.odptAllowed()) quietly { repo.info(s.stop) } else null
        if (s === session) _state.update { it.copy(info = info) }
    }

    private suspend fun <T> quietly(f: suspend () -> T): T? = try {
        f()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    private fun refresh() {
        val permitted = permitted()
        val here = fix?.takeIf { elapsed() - it.elapsedRealtimeNanos / 1e9 < 60 }?.let { it.latitude to it.longitude }
        val snapshot = session?.snapshot(repo.now(), elapsed(), repo.odptAllowed(), permitted, _state.value.settings) ?: Snapshot(repo.now())
        _state.update { it.copy(hasPermission = permitted, here = here, snapshot = snapshot) }
    }

    fun select(stop: Stop) {
        repo.stop = stop
        session = Session(stop)
        _state.update { it.copy(stop = stop, info = null, snapshot = Snapshot(repo.now())) }
        if (jobs.isNotEmpty()) start()
    }

    fun pin(id: String) {
        session?.togglePin(id)
        refresh()
    }

    fun setSettings(s: WalkSettings) {
        repo.settings = s
        _state.update { it.copy(settings = s) }
        refresh()
    }
}
