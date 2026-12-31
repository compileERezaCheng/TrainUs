package com.compileerezacheng.trainus.ui.workout

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.compileerezacheng.trainus.R
import com.compileerezacheng.trainus.domain.CompletedWorkout
import com.compileerezacheng.trainus.domain.Exercise
import com.compileerezacheng.trainus.domain.ExerciseSet
import com.compileerezacheng.trainus.domain.MuscleGroup
import com.compileerezacheng.trainus.domain.MuscleGroup.*
import com.compileerezacheng.trainus.ui.components.BackButton
import com.compileerezacheng.trainus.ui.currentAppLocale
import com.compileerezacheng.trainus.ui.formatWeight
import com.compileerezacheng.trainus.ui.muscleName
import java.text.Collator
import java.text.Normalizer

private data class CatalogEntry(
    val id: String,
    val name: Int,
    val art: Int,
    val primary: MuscleGroup,
    val secondary: Set<MuscleGroup> = emptySet(),
    val machine: Boolean = false,
) {
    val muscles: Set<MuscleGroup> get() = setOf(primary) + secondary
}

private val catalog = listOf(
    CatalogEntry("bench-press", R.string.exercise_bench_press, R.drawable.exercise_bench_press, CHEST, setOf(TRICEPS, SHOULDERS)),
    CatalogEntry("squat", R.string.exercise_squat, R.drawable.exercise_squat, QUADRICEPS, setOf(GLUTES)),
    CatalogEntry("row", R.string.exercise_row, R.drawable.exercise_row, UPPER_BACK, setOf(LATS, BICEPS)),
    CatalogEntry("curl", R.string.exercise_curl, R.drawable.exercise_curl, BICEPS),
    CatalogEntry("triceps-extension", R.string.exercise_triceps_extension, R.drawable.exercise_triceps_extension, TRICEPS),
    CatalogEntry("shoulder-press", R.string.exercise_shoulder_press, R.drawable.exercise_shoulder_press, SHOULDERS, setOf(TRICEPS)),
    CatalogEntry("crunch", R.string.exercise_crunch, R.drawable.exercise_crunch, ABS),
    CatalogEntry("shrug", R.string.exercise_shrug, R.drawable.exercise_shrug, TRAPS),
    CatalogEntry("wrist-curl", R.string.exercise_wrist_curl, R.drawable.exercise_wrist_curl, FOREARMS),
    CatalogEntry("hip-thrust", R.string.exercise_hip_thrust, R.drawable.exercise_hip_thrust, GLUTES, setOf(HAMSTRINGS)),
    CatalogEntry("romanian-deadlift", R.string.exercise_romanian_deadlift, R.drawable.exercise_romanian_deadlift, HAMSTRINGS, setOf(GLUTES, LOWER_BACK)),
    CatalogEntry("calf-raise", R.string.exercise_calf_raise, R.drawable.exercise_calf_raise, CALVES),
    CatalogEntry("leg-press", R.string.exercise_leg_press, R.drawable.exercise_leg_press, QUADRICEPS, setOf(GLUTES), machine = true),
    CatalogEntry("chest-press", R.string.exercise_chest_press, R.drawable.exercise_chest_press, CHEST, setOf(TRICEPS, SHOULDERS), machine = true),
    CatalogEntry("lat-pulldown", R.string.exercise_lat_pulldown, R.drawable.exercise_lat_pulldown, LATS, setOf(BICEPS, UPPER_BACK), machine = true),
    CatalogEntry("leg-curl", R.string.exercise_leg_curl, R.drawable.exercise_leg_curl, HAMSTRINGS, setOf(CALVES), machine = true),
    CatalogEntry("cable-pushdown", R.string.exercise_cable_pushdown, R.drawable.exercise_cable_pushdown, TRICEPS, machine = true),
    CatalogEntry("face-pull", R.string.exercise_face_pull, R.drawable.exercise_face_pull, SHOULDERS, setOf(UPPER_BACK, TRAPS), machine = true),
    CatalogEntry("lumbar-extension", R.string.exercise_lumbar_extension, R.drawable.exercise_lumbar_extension, LOWER_BACK, machine = true),
    CatalogEntry("leg-extension", R.string.exercise_leg_extension, R.drawable.exercise_leg_extension, QUADRICEPS, machine = true),
    CatalogEntry("barbell-curl", R.string.exercise_barbell_curl, R.drawable.exercise_barbell_curl, BICEPS, setOf(FOREARMS)),
    CatalogEntry("hammer-curl", R.string.exercise_hammer_curl, R.drawable.exercise_hammer_curl, BICEPS, setOf(FOREARMS)),
    CatalogEntry("concentration-curl", R.string.exercise_concentration_curl, R.drawable.exercise_concentration_curl, BICEPS),
    CatalogEntry("preacher-curl", R.string.exercise_preacher_curl, R.drawable.exercise_preacher_curl, BICEPS),
    CatalogEntry("incline-curl", R.string.exercise_incline_curl, R.drawable.exercise_incline_curl, BICEPS),
    CatalogEntry("cable-curl", R.string.exercise_cable_curl, R.drawable.exercise_cable_curl, BICEPS, setOf(FOREARMS), machine = true),
    CatalogEntry("rope-pushdown", R.string.exercise_rope_pushdown, R.drawable.exercise_rope_pushdown, TRICEPS, machine = true),
    CatalogEntry("single-arm-rope-pushdown", R.string.exercise_single_arm_rope_pushdown, R.drawable.exercise_single_arm_rope_pushdown, TRICEPS, machine = true),
    CatalogEntry("overhead-rope-extension", R.string.exercise_overhead_rope_extension, R.drawable.exercise_overhead_rope_extension, TRICEPS, machine = true),
    CatalogEntry("forward-cable-extension", R.string.exercise_forward_cable_extension, R.drawable.exercise_forward_cable_extension, TRICEPS, machine = true),
    CatalogEntry("skull-crusher", R.string.exercise_skull_crusher, R.drawable.exercise_skull_crusher, TRICEPS),
    CatalogEntry("dips", R.string.exercise_dips, R.drawable.exercise_dips, TRICEPS, setOf(CHEST, SHOULDERS)),
    CatalogEntry("incline-bench-press", R.string.exercise_incline_bench_press, R.drawable.exercise_incline_bench_press, CHEST, setOf(SHOULDERS, TRICEPS)),
    CatalogEntry("dumbbell-bench-press", R.string.exercise_dumbbell_bench_press, R.drawable.exercise_dumbbell_bench_press, CHEST, setOf(TRICEPS, SHOULDERS)),
    CatalogEntry("dumbbell-fly", R.string.exercise_dumbbell_fly, R.drawable.exercise_dumbbell_fly, CHEST, setOf(SHOULDERS)),
    CatalogEntry("push-up", R.string.exercise_push_up, R.drawable.exercise_push_up, CHEST, setOf(TRICEPS, SHOULDERS)),
    CatalogEntry("cable-crossover", R.string.exercise_cable_crossover, R.drawable.exercise_cable_crossover, CHEST, setOf(SHOULDERS), machine = true),
    CatalogEntry("pec-deck", R.string.exercise_pec_deck, R.drawable.exercise_pec_deck, CHEST, setOf(SHOULDERS), machine = true),
    CatalogEntry("deadlift", R.string.exercise_deadlift, R.drawable.exercise_deadlift, LOWER_BACK, setOf(GLUTES, HAMSTRINGS, TRAPS)),
    CatalogEntry("pull-up", R.string.exercise_pull_up, R.drawable.exercise_pull_up, LATS, setOf(BICEPS, UPPER_BACK)),
    CatalogEntry("dumbbell-row", R.string.exercise_dumbbell_row, R.drawable.exercise_dumbbell_row, UPPER_BACK, setOf(LATS, BICEPS)),
    CatalogEntry("seated-cable-row", R.string.exercise_seated_cable_row, R.drawable.exercise_seated_cable_row, UPPER_BACK, setOf(LATS, BICEPS), machine = true),
    CatalogEntry("t-bar-row", R.string.exercise_t_bar_row, R.drawable.exercise_t_bar_row, UPPER_BACK, setOf(LATS, BICEPS)),
    CatalogEntry("lateral-raise", R.string.exercise_lateral_raise, R.drawable.exercise_lateral_raise, SHOULDERS),
    CatalogEntry("front-raise", R.string.exercise_front_raise, R.drawable.exercise_front_raise, SHOULDERS),
    CatalogEntry("rear-delt-fly", R.string.exercise_rear_delt_fly, R.drawable.exercise_rear_delt_fly, SHOULDERS, setOf(UPPER_BACK)),
    CatalogEntry("arnold-press", R.string.exercise_arnold_press, R.drawable.exercise_arnold_press, SHOULDERS, setOf(TRICEPS)),
    CatalogEntry("lunge", R.string.exercise_lunge, R.drawable.exercise_lunge, QUADRICEPS, setOf(GLUTES, HAMSTRINGS)),
    CatalogEntry("bulgarian-split-squat", R.string.exercise_bulgarian_split_squat, R.drawable.exercise_bulgarian_split_squat, QUADRICEPS, setOf(GLUTES)),
    CatalogEntry("hack-squat", R.string.exercise_hack_squat, R.drawable.exercise_hack_squat, QUADRICEPS, setOf(GLUTES), machine = true),
    CatalogEntry("hip-adduction", R.string.exercise_hip_adduction, R.drawable.exercise_hip_adduction, LEGS, machine = true),
    CatalogEntry("hip-abduction", R.string.exercise_hip_abduction, R.drawable.exercise_hip_abduction, GLUTES, machine = true),
    CatalogEntry("seated-calf-raise", R.string.exercise_seated_calf_raise, R.drawable.exercise_seated_calf_raise, CALVES, machine = true),
    CatalogEntry("hanging-leg-raise", R.string.exercise_hanging_leg_raise, R.drawable.exercise_hanging_leg_raise, ABS),
    CatalogEntry("cable-crunch", R.string.exercise_cable_crunch, R.drawable.exercise_cable_crunch, ABS, machine = true),
)

private val catalogById = catalog.associateBy { it.id }

private val cableExerciseIds = setOf(
    "lat-pulldown", "cable-pushdown", "face-pull", "cable-curl", "rope-pushdown", "single-arm-rope-pushdown",
    "overhead-rope-extension", "forward-cable-extension", "cable-crossover", "seated-cable-row", "cable-crunch",
)

internal fun isCableExercise(exerciseId: String) = exerciseId in cableExerciseIds

@Composable
internal fun exerciseOptions(): List<Exercise> = catalog.map {
    Exercise(it.id, stringResource(it.name), it.muscles, it.primary)
}

@Composable
internal fun localizedExerciseName(exercise: Exercise): String =
    catalogById[exercise.id]?.let { stringResource(it.name) } ?: exercise.name

@Composable
internal fun ExerciseIllustration(exercise: Exercise, modifier: Modifier = Modifier) {
    val art = catalogById[exercise.id]?.art
    if (art == null) Spacer(modifier)
    else Icon(painterResource(art), contentDescription = null, modifier, tint = MaterialTheme.colorScheme.primary)
}

private enum class ExerciseFilter(val label: Int, vararg val muscles: MuscleGroup) {
    ALL(R.string.exercise_picker_all),
    CHEST(R.string.muscle_chest, MuscleGroup.CHEST),
    BACK(R.string.muscle_back, MuscleGroup.BACK, UPPER_BACK, LATS, LOWER_BACK, TRAPS),
    SHOULDERS(R.string.muscle_shoulders, MuscleGroup.SHOULDERS),
    BICEPS(R.string.muscle_biceps, MuscleGroup.BICEPS),
    TRICEPS(R.string.muscle_triceps, MuscleGroup.TRICEPS),
    LEGS(R.string.muscle_legs, MuscleGroup.LEGS, QUADRICEPS, HAMSTRINGS, GLUTES, CALVES),
    ABS(R.string.muscle_abs, MuscleGroup.ABS),
    FOREARMS(R.string.muscle_forearms, MuscleGroup.FOREARMS),
    MACHINES(R.string.exercise_picker_machines),
}

private data class PickerOption(val exercise: Exercise, val name: String, val searchText: String)

private val accents = Regex("\\p{M}")

private fun plainText(text: String) = Normalizer.normalize(text, Normalizer.Form.NFD).replace(accents, "").lowercase()

/** History is ordered from newest to oldest. */
internal fun lastSets(history: List<CompletedWorkout>, exerciseId: String): List<ExerciseSet> =
    history.firstNotNullOfOrNull { workout ->
        workout.sets.filter { it.exercise.id == exerciseId }.ifEmpty { null }
    }.orEmpty()

internal fun recentExerciseIds(history: List<CompletedWorkout>, limit: Int): List<String> =
    history.asSequence().flatMap { it.sets }.map { it.exercise.id }.distinct().take(limit).toList()

@Composable
internal fun setLabel(set: ExerciseSet): String =
    stringResource(R.string.set_value, formatWeight(set.stackKg, currentAppLocale()), set.repetitions)

@Composable
internal fun realLoad(weightKg: Double): String =
    stringResource(R.string.real_load, formatWeight(weightKg, currentAppLocale()))

@Composable
private fun primaryMuscleName(exercise: Exercise): String =
    stringResource(muscleName(catalogById[exercise.id]?.primary ?: exercise.primaryMuscleGroup))

@Composable
internal fun ExercisePicker(
    exercises: List<Exercise>,
    history: List<CompletedWorkout>,
    onDismiss: () -> Unit,
    onSelect: (Exercise) -> Unit,
) {
    var filter by rememberSaveable { mutableStateOf(ExerciseFilter.ALL) }
    var search by rememberSaveable { mutableStateOf("") }
    val grid = rememberLazyGridState()
    val collator = Collator.getInstance(currentAppLocale())
    val options = exercises.map { exercise ->
        val name = localizedExerciseName(exercise)
        PickerOption(exercise, name, plainText("$name ${primaryMuscleName(exercise)}"))
    }.sortedWith { a, b -> collator.compare(a.name, b.name) }
    val words = plainText(search).split(' ').filter(String::isNotBlank)
    val found = options.filter { option ->
        val entry = catalogById[option.exercise.id]
        when (filter) {
            ExerciseFilter.ALL -> true
            ExerciseFilter.MACHINES -> entry?.machine == true
            else -> (entry?.primary ?: option.exercise.primaryMuscleGroup) in filter.muscles
        } && words.all { it in option.searchText }
    }
    val recentIds = remember(history) { recentExerciseIds(history, 6) }
    val recent = recentIds.mapNotNull { id -> found.firstOrNull { it.exercise.id == id } }
    LaunchedEffect(filter, search) { grid.scrollToItem(0) }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.imePadding()) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BackButton(R.string.exercise_picker_back, onDismiss)
                    Text(stringResource(R.string.choose_exercise), style = MaterialTheme.typography.titleLarge)
                }
                OutlinedTextField(
                    value = search,
                    onValueChange = { search = it },
                    placeholder = { Text(stringResource(R.string.exercise_search)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).testTag("exercise-search"),
                )
                LazyRow(
                    Modifier.fillMaxWidth().testTag("exercise-filters"),
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(ExerciseFilter.entries) { entry ->
                        FilterChip(
                            selected = filter == entry,
                            onClick = { filter = entry },
                            label = { Text(stringResource(entry.label)) },
                            modifier = Modifier.testTag("exercise-filter-${entry.name.lowercase()}"),
                        )
                    }
                }
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(300.dp),
                    state = grid,
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f).fillMaxWidth().testTag("exercise-picker"),
                ) {
                    if (found.isEmpty()) heading(R.string.exercise_none_found)
                    if (recent.isNotEmpty()) {
                        heading(R.string.exercise_recent)
                        items(recent, key = { it.exercise.id }) { ExerciseOption(it.exercise, history, onSelect) }
                        if (recent.size < found.size) heading(R.string.exercise_others)
                    }
                    items(found - recent.toSet(), key = { it.exercise.id }) { ExerciseOption(it.exercise, history, onSelect) }
                }
            }
        }
    }
}

internal fun LazyGridScope.heading(text: Int) = item(key = "heading-$text", span = { GridItemSpan(maxLineSpan) }) {
    Text(
        stringResource(text),
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 4.dp).semantics { heading() },
    )
}

@Composable
internal fun ExerciseOption(
    exercise: Exercise,
    history: List<CompletedWorkout>,
    onSelect: (Exercise) -> Unit,
    enabled: Boolean = true,
) {
    val last = lastSets(history, exercise.id).firstOrNull()
    val muscle = primaryMuscleName(exercise)
    Card(
        onClick = { onSelect(exercise) },
        enabled = enabled,
        modifier = Modifier.fillMaxWidth().testTag("exercise-option-${exercise.id}"),
    ) {
        ExerciseHeading(
            exercise,
            if (last == null) muscle
            else muscle + " · " + stringResource(R.string.last_time, setLabel(last)),
            Modifier.padding(10.dp),
        )
    }
}

@Composable
internal fun ExerciseHeading(exercise: Exercise, detail: String, modifier: Modifier = Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        ExerciseIllustration(exercise, Modifier.size(56.dp))
        Column(Modifier.weight(1f)) {
            Text(localizedExerciseName(exercise), style = MaterialTheme.typography.titleMedium)
            Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
