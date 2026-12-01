package com.compileerezacheng.trainus.ui.workout

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.compileerezacheng.trainus.R
import com.compileerezacheng.trainus.domain.Exercise
import com.compileerezacheng.trainus.domain.MuscleGroup
import com.compileerezacheng.trainus.domain.MuscleGroup.*
import com.compileerezacheng.trainus.ui.components.BackButton
import com.compileerezacheng.trainus.ui.muscleName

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
)

private val catalogById = catalog.associateBy { it.id }

@Composable
internal fun exerciseOptions(): List<Exercise> = catalog.map {
    Exercise(it.id, stringResource(it.name), it.muscles, it.primary)
}

@Composable
internal fun localizedExerciseName(exercise: Exercise): String =
    catalogById[exercise.id]?.let { stringResource(it.name) } ?: exercise.name

@Composable
internal fun ExercisePicker(exercises: List<Exercise>, onDismiss: () -> Unit, onSelect: (Exercise) -> Unit) {
    var machinesOnly by rememberSaveable { mutableStateOf(false) }
    val grid = rememberLazyGridState()
    val options = if (machinesOnly) exercises.filter { catalogById[it.id]?.machine == true } else exercises
    LaunchedEffect(machinesOnly) { grid.scrollToItem(0) }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BackButton(R.string.exercise_picker_back, onDismiss)
                    Text(stringResource(R.string.choose_exercise), style = MaterialTheme.typography.titleLarge)
                }
                Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = !machinesOnly,
                        onClick = { machinesOnly = false },
                        label = { Text(stringResource(R.string.exercise_picker_all)) },
                    )
                    FilterChip(
                        selected = machinesOnly,
                        onClick = { machinesOnly = true },
                        label = { Text(stringResource(R.string.exercise_picker_machines)) },
                        modifier = Modifier.testTag("exercise-filter-machines"),
                    )
                }
                LazyVerticalGrid(
                    columns = GridCells.Fixed(2),
                    state = grid,
                    contentPadding = PaddingValues(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.weight(1f).fillMaxWidth().testTag("exercise-picker"),
                ) {
                    items(options, key = { it.id }) { exercise ->
                        val entry = catalogById[exercise.id]
                        Card(onClick = { onSelect(exercise) }, modifier = Modifier.testTag("exercise-option-${exercise.id}")) {
                            entry?.let {
                                Image(
                                    painterResource(it.art),
                                    contentDescription = null,
                                    modifier = Modifier.fillMaxWidth().aspectRatio(1.5f),
                                )
                            }
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(localizedExerciseName(exercise), style = MaterialTheme.typography.titleMedium)
                                Text(
                                    stringResource(R.string.exercise_primary_muscle,
                                        stringResource(muscleName(entry?.primary ?: exercise.primaryMuscleGroup))),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                val secondary = entry?.secondary ?: (exercise.muscleGroups - exercise.primaryMuscleGroup)
                                if (secondary.isNotEmpty()) {
                                    Text(
                                        stringResource(R.string.exercise_secondary_muscles,
                                            secondary.map { stringResource(muscleName(it)) }.joinToString()),
                                        style = MaterialTheme.typography.bodyMedium,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
