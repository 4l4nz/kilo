package app.kilo.domain.training

import kotlinx.serialization.Serializable

/** Training preferences and the gear you own (openGym Settings → Workout / Equipment). */
@Serializable
data class TrainingSettings(
    /** Rest after a set when the exercise has none of its own; 0 turns the timer off. */
    val defaultRestSec: Int = 90,
    val restPauseSec: Int = 15,
    val effort: EffortScale = EffortScale.NONE,
    /** Planned sessions open at the plan's reps (false) or last session's (true). */
    val startFromLast: Boolean = false,
    val vibrate: Boolean = true,
    val sound: Boolean = false,
    val flash: Boolean = false,
    /** Timed sets keep counting past the target until you tap done. */
    val keepTimingAfterTarget: Boolean = false,
    val collapseDone: Boolean = false,
    /** Plate size (kg) → pairs owned; empty means the standard set. */
    val plates: Map<String, Int> = emptyMap(),
    /** Dumbbells owned (kg each), lightest first; empty means not listed. */
    val dumbbells: List<Double> = emptyList(),
    /** Exercise id → bar weight; 0 means no bar. */
    val barWeights: Map<String, Double> = emptyMap(),
    val loadKinds: Map<String, LoadKind> = emptyMap(),
    /** Exercise id → what a dumbbell weight means by default. */
    val dbLoads: Map<String, DbLoad> = emptyMap(),
    /** Equipment groups you have; empty means everything. */
    val myEquipment: Set<EquipmentGroup> = emptySet(),
    val favourites: List<String> = emptyList(),
    /** Exercise id → a standing note shown every session. */
    val exerciseNotes: Map<String, String> = emptyMap(),
) {
    fun isFavourite(id: String) = id in favourites
}

/** Bars, plates and dumbbells (openGym lib/bar.js, plates.js, dumbbells.js). */
object Equipment {
    private val BAR_KG = mapOf("barbell" to 20.0, "olympic barbell" to 20.0, "ez barbell" to 10.0, "smith machine" to 9.0, "trap bar" to 25.0)
    val PLATE_SIZES = listOf(25.0, 20.0, 15.0, 10.0, 5.0, 2.5, 1.25, 0.5)
    private val UNCOMMON = setOf(0.5)
    const val DEFAULT_PAIRS = 6
    private val SINGLE_EQ = setOf("weighted", "sled machine")

    fun usesBar(e: Exercise?) = e != null && e.equipment in BAR_KG

    fun defaultBar(equipment: String): Double? = BAR_KG[equipment]

    /** The bar for a bar exercise (your own weight wins, 0 = no bar), null otherwise. */
    fun barWeight(s: TrainingSettings, e: Exercise?): Double? {
        if (!usesBar(e)) return null
        return s.barWeights[e!!.id] ?: defaultBar(e.equipment)
    }

    /** What is there before any plate goes on. */
    fun baseWeight(s: TrainingSettings, e: Exercise?): Double = e?.let { s.barWeights[it.id] ?: defaultBar(it.equipment) } ?: 0.0

    fun loadKind(s: TrainingSettings, e: Exercise?, bodyweight: Boolean): LoadKind {
        if (e == null) return LoadKind.NONE
        s.loadKinds[e.id]?.let { return it }
        return when {
            usesBar(e) -> LoadKind.PAIRS
            e.equipment == "band" || e.equipment == "resistance band" -> LoadKind.NONE
            e.equipment in SINGLE_EQ || bodyweight -> LoadKind.SINGLE
            else -> LoadKind.NONE
        }
    }

    data class Plate(val kg: Double, val pairs: Int)

    fun ownsPlates(s: TrainingSettings) = s.plates.any { (k, v) -> (k.toDoubleOrNull() ?: 0.0) > 0 && v > 0 }

    /** The plates you can load, heaviest first; the standard set when you have not counted yours. */
    fun inventory(s: TrainingSettings): List<Plate> {
        val own = s.plates.mapNotNull { (k, v) -> k.toDoubleOrNull()?.takeIf { it > 0 && v > 0 }?.let { Plate(it, v) } }
        val list = own.ifEmpty { PLATE_SIZES.filter { it !in UNCOMMON }.map { Plate(it, DEFAULT_PAIRS) } }
        return list.sortedByDescending { it.kg }
    }

    data class Stack(val plates: List<Double>, val missing: Double)

    /**
     * Plates for [weight] from [inv]: heaviest-first greedy when it lands exactly, else the fewest
     * plates that do, else the closest load below and what is missing.
     */
    fun plateStack(weight: Double, inv: List<Plate>): Stack {
        val q = 4
        val requested = maxOf(0.0, weight)
        val target = kotlin.math.floor(requested * q).toInt()
        if (target == 0) return Stack(emptyList(), requested)
        val items = inv.filter { it.kg > 0 && it.pairs > 0 }.sortedByDescending { it.kg }
        fun unit(kg: Double) = kotlin.math.round(kg * q).toInt()
        val greedy = mutableListOf<Double>()
        var left = target
        for (p in items) {
            var k = minOf(p.pairs, left / unit(p.kg))
            while (k-- > 0) { greedy += p.kg; left -= unit(p.kg) }
        }
        val all = items.sumOf { unit(it.kg) * it.pairs }
        if (left == 0 || target >= all) return Stack(greedy, requested - (target - left).toDouble() / q)
        val n = items.size
        val inf = 1_000_000_000
        val f = Array(n + 1) { IntArray(target + 1) { inf } }
        f[n][0] = 0
        for (i in n - 1 downTo 0) {
            val u = unit(items[i].kg)
            val cap = items[i].pairs
            for (s in 0..target) {
                var best = f[i + 1][s]
                var k = 1
                while (k <= cap && k * u <= s) {
                    val v = f[i + 1][s - k * u]
                    if (v < inf && v + k < best) best = v + k
                    k++
                }
                f[i][s] = best
            }
        }
        var sum = target
        while (sum > 0 && f[0][sum] >= inf) sum--
        val plates = mutableListOf<Double>()
        var s = sum
        for (i in 0 until n) {
            val u = unit(items[i].kg)
            val cap = items[i].pairs
            for (k in minOf(cap, s / u) downTo 0) {
                if (f[i + 1][s - k * u] < inf && f[i + 1][s - k * u] + k == f[i][s]) {
                    repeat(k) { plates += items[i].kg }
                    s -= k * u
                    break
                }
            }
        }
        return Stack(plates, requested - sum.toDouble() / q)
    }

    data class RowLoad(val kind: LoadKind, val barOnly: Boolean, val perSide: Double, val plates: List<Double>, val missing: Double)

    /** The load line for a set: null when there is nothing to load. */
    fun rowLoad(kind: LoadKind, weight: Double?, base: Double, inv: List<Plate>): RowLoad? {
        if (kind == LoadKind.NONE) return null
        val w = weight ?: return null
        if (w <= 0) return null
        val b = maxOf(0.0, base)
        if (w <= b) return RowLoad(kind, true, 0.0, emptyList(), 0.0)
        val per = kotlin.math.round((w - b) / (if (kind == LoadKind.PAIRS) 2 else 1) * 100) / 100
        val stock = if (kind == LoadKind.SINGLE) inv.map { it.copy(pairs = it.pairs * 2) } else inv
        val stack = plateStack(per, stock)
        return RowLoad(kind, false, per, stack.plates, stack.missing)
    }

    // ----- Dumbbells -----

    private const val EPS = 1e-6
    private val ONE_ARM = Regex("\\b(one|single)[- ]?(arm|hand|handed)\\b", RegexOption.IGNORE_CASE)

    fun isBell(e: Exercise?) = e?.equipment == "dumbbell" || e?.equipment == "kettlebell"
    fun bellsIn(e: Exercise?, perSide: Boolean) = if (perSide || ONE_ARM.containsMatchIn(e?.nameEn.orEmpty())) 1 else 2

    fun dbLoad(s: TrainingSettings, e: Exercise?, slot: DbLoad?): DbLoad? = slot ?: e?.let { s.dbLoads[it.id] }

    /** The factor that turns a weight meant as [from] into the same load meant as [to]. */
    fun meaningFactor(from: DbLoad?, to: DbLoad?, bells: Int): Double {
        if (from == to || from == null || to == null || bells == 1) return 1.0
        return if (from == DbLoad.EACH) bells.toDouble() else 1.0 / bells
    }

    /** The loads a dumbbell lift can be done at with the bells you own, or null when the grid decides. */
    fun ownedWeights(s: TrainingSettings, e: Exercise?, bodyweight: Boolean, perSide: Boolean, meaning: DbLoad?): List<Double>? {
        if (e?.equipment != "dumbbell" || bodyweight) return null
        val ws = s.dumbbells.filter { it > 0 }.distinct().sorted()
        if (ws.isEmpty()) return null
        return if (meaning == DbLoad.TOTAL && bellsIn(e, perSide) == 2) ws.map { round3(it * 2) } else ws
    }

    fun ownedUp(ws: List<Double>, w: Double, n: Int = 1): Double? {
        val above = ws.filter { it > w + EPS }
        if (above.isEmpty()) return null
        return above[minOf(n, above.size) - 1]
    }

    fun ownedDown(ws: List<Double>, w: Double): Double? = ws.filter { it < w - EPS }.lastOrNull()

    fun ownedFloor(ws: List<Double>, x: Double): Double = ws.filter { it <= x + EPS }.lastOrNull() ?: ws.firstOrNull() ?: 0.0

    fun ownedDeload(ws: List<Double>, w: Double, factor: Double): Double {
        val below = ws.filter { it < w - EPS }
        if (below.isEmpty()) return w
        val ideal = w * factor
        return below.reduce { best, x ->
            val dx = kotlin.math.abs(x - ideal)
            val db = kotlin.math.abs(best - ideal)
            if (dx < db - EPS || (dx <= db + EPS && x > best)) x else best
        }
    }

    fun ownedAround(ideal: Double, ws: List<Double>, max: Double, strict: Boolean): List<Double> {
        if (ideal <= 0 || max <= 0) return emptyList()
        val ok = ws.filter { it > 0 && it <= max + 1e-9 && (!strict || it < max - 1e-9) }
        val low = ok.lastOrNull { it <= ideal + EPS }
        val high = ok.firstOrNull { it >= ideal - EPS }
        return listOfNotNull(low, high).distinct().sorted()
    }

    /** Where a drop-set's next weight may land: owned bells or owned plates; null means the step's grid. */
    fun dropGrid(s: TrainingSettings, e: Exercise?, bodyweight: Boolean, perSide: Boolean, meaning: DbLoad?): ((Double) -> Double)? {
        ownedWeights(s, e, bodyweight, perSide, meaning)?.let { owned -> return { w -> ownedFloor(owned, w) } }
        val kind = loadKind(s, e, bodyweight)
        if (ownsPlates(s) && kind != LoadKind.NONE) {
            val base = baseWeight(s, e)
            val inv = inventory(s)
            val per = if (kind == LoadKind.PAIRS) 2 else 1
            return { w ->
                if (w <= base) {
                    if (base > 0) base else w
                } else {
                    val load = rowLoad(kind, w, base, inv)!!
                    base + per * maxOf(0.0, load.perSide - load.missing)
                }
            }
        }
        return null
    }

    fun round3(v: Double) = kotlin.math.round(v * 1000) / 1000
}
