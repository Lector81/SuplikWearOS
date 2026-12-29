package pl.lector.suplawear

import java.text.Collator
import java.util.Locale

/** Rodzaje kanalow i polecenia: te same numery co w channels.h */
object Kind { const val READONLY = 0; const val GATE = 1; const val LOCK = 2; const val SWITCH = 3; const val SHUTTER = 4; const val VALVE = 5; const val HVAC = 6; const val SCENE = 7 }
object Op { const val HOLD = 0; const val A = 1; const val B = 2; const val STOP = 4; const val SET = 5; const val TEMP = 6; const val MANUAL = 7; const val PROGRAM = 8; const val TIMER = 9 }
/** Sceny maja numery od SCENE_ID, grupy ujemne, kanaly wlasne */
const val SCENE_ID = 1_000_000_000
object Gate { const val CLOSED = 1; const val OPEN = 2; const val MIXED = 3
    /** Ten sam numer 3 dla pojedynczej bramy znaczy: czesciowo otwarta (czujnik czesciowego otwarcia), zwykle w ruchu */
    const val PARTIAL = 3 }

data class Location(val id: Int, val name: String)

data class Channel(
    val id: Int, val location: Int, val func: Int, val kind: Int, val icon: Int, val color: Int,
    val online: Boolean, val on: Boolean, val gate: Int, val level: Int, val slider: Boolean,
    val temp10: Int?, val set10: Int?, val setTo10: Int, val dual: Boolean, val mode: Int,
    val name: String, val kindName: String, val state: String,
    /** Odczyt licznika przypisanego do przekaznika, np. "125,4 kWh" */
    val usage: String = "",
    /** Pomiary i stany kanalow przypisanych do tego kanalu */
    val details: List<String> = emptyList(),
    /** Koniec sceny albo odliczania wedlug SystemClock.elapsedRealtime(), 0 = nie trwa */
    val endsAt: Long = 0,
    /** Przekaznik, ktory umie wlaczyc sie na podany czas; timerTo = stan po odliczeniu */
    val timer: Boolean = false, val timerTo: Boolean = false,
) {
    /** Grupa kanalow: ujemny numer, w details jej sklad ze stanami */
    val group: Boolean get() = id < 0
    /** Scena, timer: ile ms do konca, 0 = nie trwa */
    fun left(now: Long): Long = if (endsAt > now) endsAt - now else 0
    /** Grupa: wlaczona (otwarta) tylko czesc kanalow */
    val partly: Boolean get() = group && mode and 1 != 0
    /** Grupa: kanaly maja rozne poziomy, level to srednia */
    val uneven: Boolean get() = group && mode and 2 != 0
    /** Druga linia na liscie */
    val summary: String get() = when {
        !online -> "Offline"
        kind == Kind.HVAC -> listOfNotNull(temp10?.let { tempText(it) + "°C" }, set10?.takeIf { mode != 0 }?.let { "zad. " + setText(it) }, state.takeIf { temp10 == null || mode == 0 })
            .joinToString(", ")
        usage.isNotEmpty() -> (if (on) "Wł. " else "Wył. ") + usage          // pelne slowo nie miesci sie obok liczby
        else -> state
    }
    fun setText(v: Int) = if (dual) tempText(v) + "-" + tempText(v + setTo10 - (set10 ?: 0)) + "°" else tempText(v) + "°"
}

data class Snapshot(val locations: List<Location> = emptyList(), val channels: List<Channel> = emptyList(), val groups: List<Channel> = emptyList(), val scenes: List<Channel> = emptyList()) {
    fun find(id: Int) = (if (id < 0) groups else if (id >= SCENE_ID) scenes else channels).firstOrNull { it.id == id }
}
data class Section(val location: Location, val channels: List<Channel>)

fun tempText(v: Int): String = (if (v < 0) "-" else "") + Math.abs(v) / 10 + "," + Math.abs(v) % 10

fun scene(id: Int, location: Int, name: String, endsAt: Long = 0) =
    Channel(id, location, 0, Kind.SCENE, SCENE_ICON, 1, true, false, 0, -1, false, null, null, 0, false, 0, name, "Scena", "", endsAt = endsAt)

/** Czas do konca sceny: "1:23", "2:05:00"; zaokraglony w gore, zeby nie pokazywac 0:00 */
fun leftText(ms: Long): String {
    val s = (ms + 999) / 1000
    return if (s >= 3600) "%d:%02d:%02d".format(Locale.ROOT, s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(Locale.ROOT, s / 60, s % 60)
}

const val TIMER_MAX = 24 * 60
/** Czas timera w minutach po nacisnieciu - albo +: do 1 h co 1 min, do 3 h co 5 min, dalej co 30 min */
fun timerStep(v: Int, up: Boolean): Int {
    val step = if (v < 60 || v == 60 && !up) 1 else if (v < 180 || v == 180 && !up) 5 else 30
    return (if (up) (v / step + 1) * step else (v - 1) / step * step).coerceIn(1, TIMER_MAX)
}
/** "45 min", "1 h", "1 h 30 min" */
fun minutesText(m: Int): String = listOfNotNull("${m / 60} h".takeIf { m >= 60 }, "${m % 60} min".takeIf { m % 60 > 0 }).joinToString(" ")

/** Format opisany w wear_core.cpp; uszkodzone wiersze sa pomijane. now = SystemClock.elapsedRealtime() z chwili utworzenia tekstu. */
fun parseSnapshot(text: String, now: Long = 0): Snapshot {
    val locations = ArrayList<Location>()
    val channels = ArrayList<Channel>()
    val groups = ArrayList<Channel>()
    val scenes = ArrayList<Channel>()
    for (line in text.split('\n')) {
        val f = line.split('\u001f')
        if (f[0] == "L" && f.size == 3) f[1].toIntOrNull()?.let { locations += Location(it, f[2]) }
        if (f[0] == "T" && f.size == 4) {
            val left = f[2].toLongOrNull() ?: 0
            val c = channels.lastOrNull()?.takeIf { it.id == f[1].toIntOrNull() } ?: continue
            channels[channels.size - 1] = c.copy(timer = true, timerTo = f[3] == "1", endsAt = if (left > 0) now + left else 0)
        }
        if (f[0] == "S" && f.size == 5) {
            val id = f[1].toIntOrNull() ?: continue
            val left = f[3].toLongOrNull() ?: 0
            scenes += scene(id, f[2].toIntOrNull() ?: 0, f[4], if (left > 0) now + left else 0)
        }
        if (f[0] != "C" && f[0] != "G" || f.size != 24) continue
        val n = (1..18).map { f[it].toIntOrNull() ?: Int.MIN_VALUE }
        if (n.any { it == Int.MIN_VALUE }) continue
        fun i(k: Int) = n[k - 1]
        (if (f[0] == "G") groups else channels) += Channel(
            i(1), i(2), i(3), i(4), i(5), i(6), i(7) != 0, i(8) != 0, i(9), i(10), i(11) != 0,
            if (i(12) != 0) i(13) else null, if (i(14) != 0) i(15) else null, i(16), i(17) != 0, i(18), f[19], f[20], f[21], f[22], f[23].split('\u001e').filter { it.isNotEmpty() },
        )
    }
    return Snapshot(locations, channels, groups, scenes)
}

/** Grupy i sceny przychodza z serwera na koncu. Dopoki ich nie ma, zostaja te z poprzedniej listy, zeby nie znikaly z ekranu i kafelka. */
fun keepGroups(now: String, before: String): String = listOf("G\u001f", "S\u001f").fold(now) { t, tag ->
    if (t.startsWith(tag) || "\n$tag" in t) t else t + before.split('\n').filter { it.startsWith(tag) }.joinToString("") { it + "\n" }
}
/** Do zapisu: bez odliczania scen i timerow, bo po czasie byloby nieprawdziwe */
fun withoutTimes(text: String): String = text.split('\n').joinToString("\n") { l ->
    val at = if (l.startsWith("S\u001f")) 3 else if (l.startsWith("T\u001f")) 2 else return@joinToString l
    l.split('\u001f').mapIndexed { i, v -> if (i == at) "0" else v }.joinToString("\u001f")
}

/** Najpierw pozycje ustawione przez uzytkownika, potem nowe (jeszcze nieustawione) w kolejnosci domyslnej */
fun <T> ordered(items: List<T>, order: List<Int>, id: (T) -> Int, default: Comparator<T>): List<T> {
    val pos = order.withIndex().associate { (i, v) -> v to i }
    val (known, fresh) = items.partition { id(it) in pos }
    return known.sortedBy { pos.getValue(id(it)) } + fresh.sortedWith(default)
}

private val collator: Collator = Collator.getInstance(Locale("pl"))
/** Domyslnie: bramy i drzwi, potem swiatla, rolety, zawory, termostaty, na koncu czujniki; w grupie alfabetycznie */
val defaultChannels: Comparator<Channel> = compareBy<Channel> { if (it.kind == Kind.READONLY) 99 else it.kind }.thenComparator { a, b -> collator.compare(a.name, b.name) }
val defaultLocations: Comparator<Location> = Comparator { a, b -> collator.compare(a.name, b.name) }

fun sections(s: Snapshot, locationOrder: List<Int>, channelOrder: (Int) -> List<Int>): List<Section> {
    val by = s.channels.groupBy { it.location }
    val known = s.locations.map { it.id }.toSet()
    val all = s.locations + by.keys.filter { it !in known }.map { Location(it, "Lokalizacja $it") }
    return ordered(all.filter { it.id in by }, locationOrder, { it.id }, defaultLocations)
        .map { l -> Section(l, ordered(by.getValue(l.id), channelOrder(l.id), { it.id }, defaultChannels)) }
}

/** Kafelek: pierwsze kanaly, ktorymi da sie sterowac, w kolejnosci z aplikacji */
fun tileChannels(s: List<Section>, max: Int = 4): List<Channel> = s.flatMap { it.channels }.filter { it.kind != Kind.READONLY }.take(max)

/** Miejsca na kafelku: zapisany wybor (0 = puste) albo, gdy go nie ma, pierwsze kanaly do sterowania */
fun tileSlots(s: List<Section>, saved: List<Int>, groups: List<Channel> = emptyList(), max: Int = 4): List<Channel?> {
    if (saved.isEmpty()) return tileChannels(s, max).let { l -> List(max) { l.getOrNull(it) } }
    val by = (s.flatMap { it.channels } + groups).associateBy { it.id }
    return List(max) { by[saved.getOrNull(it) ?: 0] }
}
/** Kanal w miejscu slot (0 = puste); wybrany juz gdzie indziej zamienia sie miejscami */
fun tilePick(now: List<Int>, slot: Int, id: Int): List<Int> {
    val l = now.toMutableList()
    val other = if (id == 0) -1 else l.indexOf(id)
    if (other >= 0) l[other] = l[slot]
    l[slot] = id
    return l
}
/** Odczyt na kafelek: czujniki i temperatura termostatu. Bram, swiatel itd. nie, bo nieaktualny stan wprowadzalby w blad. */
val Channel.reading: String? get() = when {
    kind == Kind.READONLY -> if (online) state.ifEmpty { "?" } else "Offline"
    kind == Kind.HVAC && temp10 != null -> if (online) tempText(temp10) + " °C" else "Offline"
    else -> null
}
/** "11:40", a z innego dnia "24.12, 11:40" */
fun readingTime(at: Long, now: Long, zone: java.time.ZoneId): String {
    val t = java.time.Instant.ofEpochMilli(at).atZone(zone)
    val today = java.time.Instant.ofEpochMilli(now).atZone(zone).toLocalDate() == t.toLocalDate()
    return t.format(java.time.format.DateTimeFormatter.ofPattern(if (today) "H:mm" else "d.MM, H:mm"))
}

/** Ikona rodzaju kanalu bez jego stanu (numery z icons.h): kafelek nie zna biezacego stanu */
fun tileIcon(icon: Int): Int = when (icon) { in 0..2 -> 0; in 3..5 -> 3; 6, 7 -> 6; 8, 9 -> 9; in 11..13 -> 11; else -> icon.coerceIn(0, SCENE_ICON) }
const val SCENE_ICON = 22

/** Grupy wedlug lokalizacji, w tej samej kolejnosci co kanaly */
fun groupSections(s: Snapshot, locationOrder: List<Int>) = sections(Snapshot(s.locations, s.groups), locationOrder) { emptyList() }
fun sceneSections(s: Snapshot, locationOrder: List<Int>) = sections(Snapshot(s.locations, s.scenes), locationOrder) { emptyList() }

fun <T> List<T>.moved(from: Int, by: Int): List<T> {
    val to = from + by
    if (from !in indices || to !in indices) return this
    return toMutableList().apply { add(to, removeAt(from)) }
}

/** "https://svr1.supla.org/" -> "svr1.supla.org" */
fun cleanServer(s: String) = s.trim().lowercase().removePrefix("https://").removePrefix("http://").substringBefore('/').substringBefore(':').replace(" ", "")
fun cleanEmail(s: String) = s.replace(" ", "").trim()
