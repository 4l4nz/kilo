package app.kilo.domain.training

/** Regions of the MuscleMap body drawing to fill for an exercise. */
data class MuscleHighlight(val primary: Set<String>, val secondary: Set<String>) {
    val isEmpty: Boolean get() = primary.isEmpty() && secondary.isEmpty()
}

/**
 * Maps the catalogue's muscle names (ExerciseDB targets and the free-text secondary muscles) to
 * MuscleMap's region slugs (third_party/musclemap).
 */
object MuscleRegions {
    private val byName: Map<String, Set<String>> = mapOf(
        "abs" to setOf("abs"),
        "abdominals" to setOf("abs"),
        "lower abs" to setOf("abs"),
        "core" to setOf("abs", "obliques"),
        "obliques" to setOf("obliques"),
        "glutes" to setOf("gluteal"),
        "abductors" to setOf("gluteal"),
        "quads" to setOf("quadriceps"),
        "quadriceps" to setOf("quadriceps"),
        "delts" to setOf("deltoids"),
        "deltoids" to setOf("deltoids"),
        "shoulders" to setOf("deltoids"),
        "rear deltoids" to setOf("deltoids"),
        "pectorals" to setOf("chest"),
        "chest" to setOf("chest"),
        "upper chest" to setOf("chest"),
        "lats" to setOf("upper-back"),
        "latissimus dorsi" to setOf("upper-back"),
        "upper back" to setOf("upper-back", "rhomboids"),
        "back" to setOf("upper-back"),
        "rhomboids" to setOf("rhomboids"),
        "biceps" to setOf("biceps"),
        "brachialis" to setOf("biceps"),
        "triceps" to setOf("triceps"),
        "calves" to setOf("calves"),
        "soleus" to setOf("calves"),
        "shins" to setOf("tibialis"),
        "hamstrings" to setOf("hamstring"),
        "spine" to setOf("lower-back"),
        "lower back" to setOf("lower-back"),
        "forearms" to setOf("forearm"),
        "grip muscles" to setOf("forearm"),
        "wrist flexors" to setOf("forearm"),
        "wrist extensors" to setOf("forearm"),
        "wrists" to setOf("forearm"),
        "adductors" to setOf("adductors"),
        "groin" to setOf("adductors"),
        "inner thighs" to setOf("adductors"),
        "levator scapulae" to setOf("trapezius", "neck"),
        "traps" to setOf("trapezius"),
        "trapezius" to setOf("trapezius"),
        "serratus anterior" to setOf("serratus"),
        "hip flexors" to setOf("hip-flexors"),
        "rotator cuff" to setOf("rotator-cuff"),
        "sternocleidomastoid" to setOf("neck"),
    )

    /** Custom exercises only know a body part. */
    private val byBodyPart: Map<String, Set<String>> = mapOf(
        "chest" to setOf("chest"),
        "back" to setOf("upper-back", "lower-back"),
        "shoulders" to setOf("deltoids"),
        "upper arms" to setOf("biceps", "triceps"),
        "lower arms" to setOf("forearm"),
        "upper legs" to setOf("quadriceps", "hamstring", "gluteal"),
        "lower legs" to setOf("calves"),
        "waist" to setOf("abs", "obliques"),
        "neck" to setOf("neck"),
    )

    fun of(name: String): Set<String> = byName[name.trim().lowercase()].orEmpty()

    /** The drawing's regions for one of the training stats' muscle groups. */
    fun of(group: Muscle): Set<String> = when (group) {
        Muscle.CHEST -> setOf("chest")
        Muscle.DELTS -> setOf("deltoids", "rotator-cuff")
        Muscle.TRICEPS -> setOf("triceps")
        Muscle.BICEPS -> setOf("biceps")
        Muscle.FOREARMS -> setOf("forearm")
        Muscle.LATS -> setOf("upper-back")
        Muscle.UPPER_BACK -> setOf("rhomboids")
        Muscle.TRAPS -> setOf("trapezius")
        Muscle.LOWER_BACK -> setOf("lower-back")
        Muscle.ABS -> setOf("abs", "obliques", "serratus")
        Muscle.GLUTES -> setOf("gluteal")
        Muscle.QUADS -> setOf("quadriceps", "hip-flexors")
        Muscle.HAMSTRINGS -> setOf("hamstring")
        Muscle.ADDUCTORS -> setOf("adductors")
        Muscle.CALVES -> setOf("calves", "tibialis")
    }

    fun of(exercise: Exercise): MuscleHighlight {
        val primary = of(exercise.target).ifEmpty { byBodyPart[exercise.bodyPart].orEmpty() }
        val secondary = exercise.secondary.flatMap(::of).toSet() - primary
        return MuscleHighlight(primary, secondary)
    }
}
