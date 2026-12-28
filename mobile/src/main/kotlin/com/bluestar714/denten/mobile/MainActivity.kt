package com.bluestar714.denten.mobile

import android.Manifest
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset as Point
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.bluestar714.denten.shared.*
import denten.*

private val Bg = Color(0xFF10141A)
private val Panel = Color(0xFF1C232D)
private val Sub = Color(0xFF9AA7B5)
private val Alert = Color(0xFFB3261E)
private val Scheme = darkColorScheme(
    primary = Color(0xFF5FD38D), onPrimary = Bg, background = Bg, surface = Bg, surfaceContainer = Panel, onSurfaceVariant = Sub,
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val bar = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT) // 背景が常に暗いので、アイコンは明るく
        enableEdgeToEdge(bar, bar)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) // 歩きながら見るため
        setContent { MaterialTheme(Scheme) { Surface(Modifier.fillMaxSize()) { App() } } }
    }
}

private enum class Screen { MAIN, STATION, SETTINGS }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun App(vm: PaceViewModel = viewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val heading by vm.heading.collectAsStateWithLifecycle()
    var screen by rememberSaveable { mutableStateOf(if (s.stop == null) Screen.STATION else Screen.MAIN) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { vm.start() }
    LifecycleStartEffect(Unit) {
        vm.start()
        onStopOrDispose { vm.stop() }
    }
    val request = { permission.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)) }
    LaunchedEffect(Unit) { if (!vm.permitted()) request() }
    val back = { screen = Screen.MAIN }
    BackHandler(screen != Screen.MAIN && s.stop != null, back)

    Scaffold(topBar = {
        TopAppBar(
            title = {
                when (screen) {
                    Screen.MAIN -> Column(Modifier.clickable { screen = Screen.STATION }) {
                        Text("${s.stop?.stationTitle ?: ""}駅 ▾", fontWeight = FontWeight.Bold)
                        Text("${s.stop?.railwayTitle ?: ""} ${s.stop?.directionTitle ?: ""}", fontSize = 13.sp, color = Sub, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Screen.STATION -> Text("駅を選ぶ")
                    Screen.SETTINGS -> Text("歩き方の設定")
                }
            },
            actions = {
                if (screen == Screen.MAIN) TextButton({ screen = Screen.SETTINGS }) { Text("設定") }
                else if (s.stop != null) TextButton(back) { Text("閉じる") }
            },
        )
    }) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            when (screen) {
                Screen.MAIN -> Main(s, heading, vm::pin, request)
                Screen.STATION -> StationPicker(vm.repo, s.here) { vm.select(it); back() }
                Screen.SETTINGS -> Settings(s, vm::setSettings)
            }
        }
    }
}

@Composable
private fun Main(s: UiState, heading: Heading?, pin: (String) -> Unit, request: () -> Unit) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { PaceCard(s, request) }
        s.route?.takeIf { s.plan?.target?.level != Level.ARRIVED }?.let { item { RouteCard(it, heading, Color(s.plan?.target?.level?.argb() ?: 0xFF5AB0FF)) } }
        s.info?.let { info ->
            item {
                Text(
                    info.text,
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(if (info.abnormal) Alert else Panel).padding(12.dp),
                    fontSize = 14.sp,
                )
            }
        }
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("電車を選ぶ(もう一度押すと自動)", fontSize = 13.sp, color = Sub)
                Text(if (s.live) "リアルタイム" else "時刻表のみ", fontSize = 13.sp, color = if (s.live) Scheme.primary else Sub)
            }
        }
        items(s.trains, key = { it.id }) { t ->
            TrainRow(t, s.plan?.options?.firstOrNull { it.train.id == t.id }, s.plan?.target?.train?.id == t.id, s.pinned == t.id, s.now) { pin(t.id) }
        }
        item {
            Text(
                CREDIT,
                fontSize = 11.sp, color = Sub, lineHeight = 16.sp,
            )
        }
    }
}

@Composable
private fun PaceCard(s: UiState, request: () -> Unit) {
    val target = s.plan?.target
    val color = Color(target?.level?.argb() ?: 0xFF9AA7B5)
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Panel).padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (s.plan == null || target == null) {
            Text(s.problem ?: "", Modifier.padding(vertical = 24.dp), fontSize = 18.sp)
            if (!s.hasPermission) Button(request) { Text("位置情報を許可") }
            return@Column
        }
        Text(target.level.title(), color = color, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        if (target.level != Level.ARRIVED) {
            Row {
                Text(kmh(target.requiredKmh), Modifier.alignByBaseline(), fontSize = 72.sp, fontWeight = FontWeight.Bold)
                Text(" km/h", Modifier.alignByBaseline(), fontSize = 20.sp, color = Sub)
            }
            SpeedBar(s.currentKmh, target.requiredKmh, s.settings.normalKmh, color)
        }
        Spacer(Modifier.height(10.dp))
        Text(s.plan!!.advice(), fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(10.dp))
        Text("${target.train.clock} ${target.train.label()}  ${target.train.wait(s.now)}", fontSize = 17.sp)
        Text("駅まで約${distance(s.plan!!.walkMeters)}", fontSize = 15.sp, color = Sub)
        s.plan!!.runFor?.let {
            Text("走れば ${it.train.clock} 発(${kmh(it.requiredKmh)} km/h)", fontSize = 14.sp, color = Color(Level.RUN.argb()))
        }
    }
}

/** 進む方向の矢印と、道筋の略図。どちらも端末の向いている方を上にする。 */
@Composable
private fun RouteCard(r: Route, heading: Heading?, color: Color) {
    val up = heading?.degrees ?: 0.0
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Panel).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
        Canvas(Modifier.size(76.dp)) {
            drawCircle(Bg)
            rotate(turnBetween(up, r.bearing).toFloat()) {
                val w = size.width
                drawPath(Path().apply { moveTo(w * 0.5f, w * 0.14f); lineTo(w * 0.73f, w * 0.43f); lineTo(w * 0.58f, w * 0.43f); lineTo(w * 0.58f, w * 0.84f); lineTo(w * 0.42f, w * 0.84f); lineTo(w * 0.42f, w * 0.43f); lineTo(w * 0.27f, w * 0.43f); close() }, color)
            }
        }
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(r.guide(), fontSize = 17.sp, fontWeight = FontWeight.Bold)
            Text(r.note(), fontSize = 12.sp, color = Sub, lineHeight = 16.sp)
            if (heading == null) Text("上が北", fontSize = 12.sp, color = Sub)
            else if (!heading.reliable) Text("方角が不正確です。端末を8の字に動かしてください", fontSize = 12.sp, lineHeight = 16.sp, color = Color(Level.BRISK.argb()))
        }
        Canvas(Modifier.size(64.dp)) {
            val half = size.width / 2 - 6.dp.toPx()
            val p = r.sketch(up).map { Point(center.x + it.east.toFloat() * half, center.y - it.north.toFloat() * half) }
            val line = Path().apply { p.forEachIndexed { i, o -> if (i == 0) moveTo(o.x, o.y) else lineTo(o.x, o.y) } }
            drawPath(line, color, style = Stroke(3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            drawCircle(Color(0xFFFFC83D), 5.dp.toPx(), p.last())
            drawCircle(Color.White, 4.dp.toPx(), p.first())
        }
    }
}

/** 今の速さ(棒)と、必要な速さ(白い線) */
@Composable
private fun SpeedBar(current: Double?, required: Double, normal: Double, color: Color) {
    val max = normal * 2
    BoxWithConstraints(Modifier.fillMaxWidth().height(14.dp).clip(RoundedCornerShape(7.dp)).background(Bg)) {
        if (current != null) Box(Modifier.fillMaxHeight().width(maxWidth * (current / max).coerceIn(0.0, 1.0).toFloat()).background(color))
        Box(Modifier.offset(x = maxWidth * (required / max).coerceIn(0.0, 0.98).toFloat()).fillMaxHeight().width(4.dp).background(Color.White))
    }
    Text(current?.let { "いま ${kmh(it)} km/h" } ?: "速さを計測中…", fontSize = 13.sp, color = Sub)
}

@Composable
private fun TrainRow(t: Train, o: Option?, target: Boolean, pinned: Boolean, now: Long, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(if (target) Color(0xFF2A3542) else Panel).clickable(onClick = onClick).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(t.clock, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text((if (pinned) "● " else "") + t.label(), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row {
                Text(t.wait(now), fontSize = 13.sp, color = Sub)
                t.delayLabel()?.let { Text("  $it", fontSize = 13.sp, color = if (!t.isLate()) Scheme.primary else Color(Level.BRISK.argb())) }
            }
        }
        if (o != null) Column(horizontalAlignment = Alignment.End) {
            Text(o.level.short(), fontSize = 13.sp, color = Color(o.level.argb()))
            if (o.level.hasPace()) Text("${kmh(o.requiredKmh)} km/h", fontSize = 13.sp, color = Sub)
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
        try { railways = repo.railways() } catch (e: java.io.IOException) { error = "路線の一覧: ${e.message}" }
    }
    LaunchedEffect(here != null, railways != null) {
        if (here != null && railways != null) try { nearby = repo.nearby(here.first, here.second) } catch (_: java.io.IOException) {}
    }
    LaunchedEffect(making) {
        val d = making ?: return@LaunchedEffect
        try { onPick(repo.makeStop(railway!!, station!!, d)) } catch (e: java.io.IOException) { error = e.message }
        making = null
    }
    BackHandler(railway != null) { if (station != null) station = null else railway = null }
    val row = @Composable { title: String, sub: String?, color: Color?, onClick: () -> Unit ->
        Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            if (color != null) Box(Modifier.padding(end = 12.dp).size(6.dp, 24.dp).background(color))
            Column { Text(title, fontSize = 17.sp); if (sub != null) Text(sub, fontSize = 13.sp, color = Sub) }
        }
    }
    val header = @Composable { t: String -> Text(t, Modifier.padding(start = 20.dp, top = 16.dp, bottom = 4.dp), fontSize = 13.sp, color = Scheme.primary) }
    LazyColumn(Modifier.fillMaxSize()) {
        error?.let { item { Text(it, Modifier.padding(20.dp), color = Color(Level.RUN.argb())) } }
        val r = railway
        val st = station
        when {
            r == null -> {
                if (repo.favorites.isNotEmpty()) item { header("よく使う駅") }
                items(repo.favorites) { f -> row(f.stationTitle + "駅", "${f.railwayTitle} ${f.directionTitle}", rgb(f.color)) { onPick(f) } }
                if (nearby.isNotEmpty()) item { header("近くの駅") }
                items(nearby) { n -> row(n.station.title + "駅", "${n.railway.title}  ${distance(n.meters)}", rgb(n.railway.color)) { railway = n.railway; station = n.station } }
                item { header("路線から選ぶ") }
                if (railways == null && error == null) item { Text("読み込み中…", Modifier.padding(20.dp)) }
                items(railways.orEmpty()) { x -> row(x.title, null, rgb(x.color)) { railway = x } }
            }
            st == null -> {
                item { header("${r.title}: 駅") }
                items(r.stations) { x -> row(x.title, null, rgb(r.color)) { station = x } }
            }
            else -> {
                item { header("${r.title} ${st.title}駅: 方向") }
                items(r.directions) { x -> row(x.title, null, rgb(r.color)) { making = x } }
            }
        }
    }
}

private fun rgb(hex: String) = Color(0xFF000000 or (hex.removePrefix("#").toLongOrNull(16) ?: 0x808080))

@Composable
private fun Settings(s: UiState, set: (WalkSettings) -> Unit) {
    val w = s.settings
    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(22.dp)) {
        Setting("普段の歩く速さ", "${kmh(w.normalKmh)} km/h", w.normalKmh.toFloat(), 3f..7f, 39) { set(w.copy(normalKmh = Math.round(it * 10) / 10.0)) }
        s.averageKmh?.let { avg -> OutlinedButton({ set(w.copy(normalKmh = Math.round(avg * 10) / 10.0)) }) { Text("今回の実測 ${kmh(avg)} km/h を使う") } }
        Setting("駅の入口からホームまで", "${w.platformSec / 60}分${two(w.platformSec % 60)}秒", w.platformSec.toFloat(), 0f..360f, 23) { set(w.copy(platformSec = Math.round(it / 15) * 15)) }
        Setting("道のりの倍率(直線距離の何倍歩くか)", "${decimal(w.detour, 2)}倍", w.detour.toFloat(), 1f..2f, 19) { set(w.copy(detour = Math.round(it * 20) / 20.0)) }
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Text("階段・エスカレーターを避ける")
            Switch(w.avoidStairs, { set(w.copy(avoidStairs = it)) })
        }
        if (s.plan != null) Text("現在地から駅まで、約${distance(s.plan!!.walkMeters)}として計算しています。経路データの無い区間は、直線距離に倍率を掛けた概算です。", fontSize = 13.sp, color = Sub)
    }
}

private fun two(n: Int) = n.toString().padStart(2, '0')

@Composable
private fun Setting(title: String, value: String, v: Float, range: ClosedFloatingPointRange<Float>, steps: Int, set: (Float) -> Unit) {
    Column {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { Text(title); Text(value, fontWeight = FontWeight.Bold) }
        Slider(v, set, valueRange = range, steps = steps)
    }
}
