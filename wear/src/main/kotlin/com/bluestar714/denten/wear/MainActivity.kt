package com.bluestar714.denten.wear

import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.foundation.Canvas
import android.Manifest
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.ScalingLazyListScope
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.material3.*
import com.bluestar714.denten.shared.*
import denten.*
import java.io.IOException

private val Sub = Color(0xFF9AA7B5)
private val Good = Color(0xFF5FD38D)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) // 歩きながら見るため
        setContent { MaterialTheme { AppScaffold { App() } } }
    }
}

private enum class Screen { MAIN, STATION, SETTINGS }

@Composable
private fun App(vm: PaceViewModel = viewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    var screen by remember { mutableStateOf(if (s.stop == null) Screen.STATION else Screen.MAIN) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { vm.start() }
    LifecycleStartEffect(Unit) {
        vm.start()
        onStopOrDispose { vm.stop() }
    }
    val request = { permission.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)) }
    LaunchedEffect(Unit) { if (!vm.permitted()) request() }
    BackHandler(screen != Screen.MAIN && s.stop != null) { screen = Screen.MAIN }
    Buzz(s)
    when (screen) {
        Screen.MAIN -> Main(s, vm::pin, { screen = Screen.STATION }, { screen = Screen.SETTINGS }, request)
        Screen.STATION -> StationPicker(vm.repo, s.here) { vm.select(it); screen = Screen.MAIN }
        Screen.SETTINGS -> Settings(s, vm::setSettings)
    }
}

/** 画面を見ていなくても気付けるよう、急ぐ必要が出たら2回、目標の電車が変わったら1回振動する。 */
@Composable
private fun Buzz(s: UiState) {
    val vibrator = LocalContext.current.getSystemService(Vibrator::class.java)
    val target = s.plan?.target
    var last by remember { mutableStateOf<Option?>(null) }
    var lastAt by remember { mutableLongStateOf(0L) }
    LaunchedEffect(target?.level, target?.train?.id) {
        val before = last
        last = target
        if (before == null || target == null || s.now - lastAt < 15) return@LaunchedEffect
        val pattern = when {
            target.train.id != before.train.id -> longArrayOf(0, 300)
            target.level > before.level && target.level != Level.ARRIVED && target.level >= Level.BRISK -> longArrayOf(0, 150, 120, 150)
            else -> return@LaunchedEffect
        }
        lastAt = s.now
        vibrator?.vibrate(VibrationEffect.createWaveform(pattern, -1))
    }
}

@Composable
private fun ListScreen(content: ScalingLazyListScope.() -> Unit) {
    val state = rememberScalingLazyListState(initialCenterItemIndex = 0)
    ScreenScaffold(state) { pad ->
        ScalingLazyColumn(Modifier.fillMaxSize(), state, contentPadding = pad, autoCentering = null, content = content)
    }
}

@Composable
private fun Main(s: UiState, pin: (String) -> Unit, station: () -> Unit, settings: () -> Unit, request: () -> Unit) {
    val height = LocalConfiguration.current.screenHeightDp.dp
    val state = rememberScalingLazyListState(initialCenterItemIndex = 0)
    ScreenScaffold(state) {
        ScalingLazyColumn(Modifier.fillMaxSize(), state, contentPadding = PaddingValues(horizontal = 12.dp), autoCentering = null) {
            item { PaceFace(s, Modifier.fillMaxWidth().height(height), request) }
            s.info?.takeIf { it.abnormal || it.notice }?.let { i ->
                item { Text(i.text, Modifier.padding(8.dp), fontSize = 13.sp, color = if (i.abnormal) Color(Level.RUN.argb()) else Color.White) }
            }
            items(s.trains) { t ->
                val o = s.plan?.options?.firstOrNull { it.train.id == t.id }
                FilledTonalButton(
                    onClick = { pin(t.id) },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text((if (s.pinned == t.id) "● " else "") + "${t.clock} ${t.label()}", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    secondaryLabel = {
                        val level = o?.let { it.level.short() + if (it.level.hasPace()) " ${kmh(it.requiredKmh)}" else "" }
                        Text(listOfNotNull(level, t.delayLabel()).joinToString("  "), color = o?.let { Color(it.level.argb()) } ?: Sub, maxLines = 1)
                    },
                )
            }
            item { Button(station, Modifier.fillMaxWidth(), label = { Text("駅を変える") }, secondaryLabel = { Text(s.stop?.let { "${it.stationTitle} ${it.railwayTitle}" } ?: "", maxLines = 1) }) }
            item { Button(settings, Modifier.fillMaxWidth(), label = { Text("歩き方の設定") }) }
            item {
                Text(
                    CREDIT,
                    Modifier.padding(horizontal = 16.dp, vertical = 24.dp), fontSize = 10.sp, color = Sub, textAlign = TextAlign.Center,
                )
            }
        }
    }
}

/** 最初の1画面。外周の弧は「必要な速さに対する今の速さ」(一周で足りている)。 */
@Composable
private fun PaceFace(s: UiState, modifier: Modifier, request: () -> Unit) {
    val target = s.plan?.target
    Box(modifier, contentAlignment = Alignment.Center) {
        if (target == null) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("${s.stop?.stationTitle ?: ""}駅", color = Sub)
                Text(s.problem ?: "", Modifier.padding(8.dp), textAlign = TextAlign.Center)
                if (!s.hasPermission) Button(request, label = { Text("許可する") })
            }
            return@Box
        }
        val color = Color(target.level.argb())
        if (target.level != Level.ARRIVED) {
            // 標準の CircularProgressIndicator では進み具合が描かれなかったため、自前で描く
            val progress = ((s.currentKmh ?: 0.0) / target.requiredKmh).coerceIn(0.0, 1.0).toFloat()
            Canvas(Modifier.fillMaxHeight().aspectRatio(1f).padding(6.dp)) {
                val stroke = Stroke(7.dp.toPx(), cap = StrokeCap.Round)
                drawArc(Color(0xFF262E38), 145f, 250f, false, style = stroke)
                if (progress > 0f) drawArc(color, 145f, 250f * progress, false, style = stroke)
            }
        }
        Column(Modifier.padding(top = 18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(target.level.title(), color = color, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            if (target.level != Level.ARRIVED) Row {
                Text(kmh(target.requiredKmh), Modifier.alignByBaseline(), fontSize = 46.sp, fontWeight = FontWeight.Bold)
                Text("km/h", Modifier.alignByBaseline(), fontSize = 13.sp, color = Sub)
            }
            Text(s.plan!!.advice(), fontSize = 15.sp, fontWeight = FontWeight.Bold)
            Text("${target.train.clock} ${target.train.dest}行", fontSize = 14.sp, maxLines = 1)
            Row {
                Text("${target.train.wait(s.now)}・${distance(s.plan!!.walkMeters)}", fontSize = 12.sp, color = Sub)
                target.train.delayLabel()?.let { Text(" $it", fontSize = 12.sp, color = if (!target.train.isLate()) Good else Color(Level.BRISK.argb())) }
            }
        }
    }
}

@Composable
private fun StationPicker(repo: Repository, here: Pair<Double, Double>?, onPick: (Stop) -> Unit) {
    var railways by remember { mutableStateOf<List<Railway>?>(null) }
    var nearby by remember { mutableStateOf(emptyList<Nearby>()) }
    var error by remember { mutableStateOf<String?>(null) }
    var railway by remember { mutableStateOf<Railway?>(null) }
    var station by remember { mutableStateOf<StationRef?>(null) }
    var making by remember { mutableStateOf<DirectionRef?>(null) }
    LaunchedEffect(Unit) {
        try { railways = repo.railways() } catch (e: IOException) { error = "路線の一覧: ${e.message}" }
    }
    LaunchedEffect(here != null, railways != null) {
        if (here != null && railways != null) try { nearby = repo.nearby(here.first, here.second) } catch (_: IOException) {}
    }
    LaunchedEffect(making) {
        val d = making ?: return@LaunchedEffect
        try { onPick(repo.makeStop(railway!!, station!!, d)) } catch (e: IOException) { error = e.message }
        making = null
    }
    BackHandler(railway != null) { if (station != null) station = null else railway = null }
    val row = @Composable { title: String, sub: String?, onClick: () -> Unit ->
        FilledTonalButton(onClick, Modifier.fillMaxWidth(), label = { Text(title) }, secondaryLabel = sub?.let { { Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis) } })
    }
    val r = railway
    val st = station
    // 段階ごとに一覧の位置を先頭へ戻す
    key(r?.id, st?.id) {
        ListScreen {
            item { ListHeader { Text(if (r == null) "駅を選ぶ" else if (st == null) r.title else "${st.title}駅の方向", textAlign = TextAlign.Center) } }
            error?.let { item { Text(it, color = Color(Level.RUN.argb())) } }
            when {
                r == null -> {
                    items(repo.favorites) { f -> row(f.stationTitle + "駅", "${f.railwayTitle} ${f.directionTitle}") { onPick(f) } }
                    items(nearby) { n -> row(n.station.title + "駅", "${n.railway.title} ${distance(n.meters)}") { railway = n.railway; station = n.station } }
                    if (railways == null && error == null) item { Text("路線を読み込み中…") }
                    items(railways.orEmpty()) { x -> row(x.title, null) { railway = x } }
                }
                st == null -> items(r.stations) { x -> row(x.title, null) { station = x } }
                else -> items(r.directions) { x -> row(x.title, null) { making = x } }
            }
        }
    }
}

@Composable
private fun Settings(s: UiState, set: (WalkSettings) -> Unit) {
    val w = s.settings
    ListScreen {
        item { ListHeader { Text("歩き方の設定") } }
        item { Stepper("普段の速さ", "${kmh(w.normalKmh)} km/h") { set(w.copy(normalKmh = (Math.round(w.normalKmh * 10 + it) / 10.0).coerceIn(3.0, 7.0))) } }
        s.averageKmh?.let { avg ->
            item { Button({ set(w.copy(normalKmh = Math.round(avg * 10) / 10.0)) }, Modifier.fillMaxWidth(), label = { Text("実測 ${kmh(avg)} を使う") }) }
        }
        item { Stepper("ホームまで", "${w.platformSec}秒") { set(w.copy(platformSec = (w.platformSec + it * 15).coerceIn(0, 360))) } }
        item { Stepper("道のりの倍率", "${decimal(w.detour, 2)}倍") { set(w.copy(detour = (Math.round(w.detour * 20 + it) / 20.0).coerceIn(1.0, 2.0))) } }
    }
}

@Composable
private fun Stepper(title: String, value: String, change: (Int) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(title, fontSize = 13.sp, color = Sub)
        Row(verticalAlignment = Alignment.CenterVertically) {
            FilledTonalIconButton({ change(-1) }) { Text("−", fontSize = 22.sp) }
            Text(value, Modifier.width(92.dp), textAlign = TextAlign.Center, fontWeight = FontWeight.Bold)
            FilledTonalIconButton({ change(1) }) { Text("+", fontSize = 22.sp) }
        }
    }
}
