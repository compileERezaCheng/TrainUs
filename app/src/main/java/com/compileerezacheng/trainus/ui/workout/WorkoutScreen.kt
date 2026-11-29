package com.compileerezacheng.trainus.ui.workout

import android.util.Log
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.compileerezacheng.trainus.R
import com.compileerezacheng.trainus.domain.CompletedWorkout
import com.compileerezacheng.trainus.domain.Exercise
import com.compileerezacheng.trainus.domain.ExerciseSet
import com.compileerezacheng.trainus.domain.MuscleGroup
import com.compileerezacheng.trainus.domain.User
import com.compileerezacheng.trainus.domain.WorkoutSession
import com.compileerezacheng.trainus.domain.calculateMuscleRanking
import com.compileerezacheng.trainus.domain.repository.WorkoutRepository
import java.math.BigDecimal
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private val localUser = User("local-profile", "Perfil local")
private val decimalWeight = Regex("[0-9]+([.,][0-9]*)?|[.,][0-9]+")

private data class Workouts(val active: WorkoutSession?, val history: List<CompletedWorkout>)

@Composable
internal fun WorkoutScreen(repository: WorkoutRepository, modifier: Modifier = Modifier) {
    var workouts by remember(repository) { mutableStateOf<Workouts?>(null) }
    var pending by remember(repository) { mutableStateOf(false) }
    var storageError by remember(repository) { mutableStateOf(false) }
    var expandedWorkoutId by rememberSaveable { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val history = workouts?.history.orEmpty()
    val ranking = remember(history) { calculateMuscleRanking(localUser, history) }

    fun runAction(action: suspend () -> Unit) {
        if (pending) return
        pending = true
        storageError = false
        scope.launch {
            try {
                action()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Log.e("WorkoutScreen", "Unable to access workouts", error)
                storageError = true
            } finally {
                pending = false
            }
        }
    }

    fun loadWorkouts() = runAction {
        workouts = Workouts(
            repository.getActiveWorkout(localUser.id),
            repository.getWorkoutHistory(localUser.id),
        )
    }

    LaunchedEffect(repository) { loadWorkouts() }

    LazyColumn(
        modifier = modifier.fillMaxSize().imePadding().testTag("workouts"),
        state = listState,
        contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Text(
                text = stringResource(R.string.app_name),
                style = MaterialTheme.typography.headlineMedium,
                modifier = Modifier.semantics { heading() },
            )
        }
        if (storageError) {
            item {
                Text(stringResource(R.string.workout_storage_error), color = MaterialTheme.colorScheme.error)
            }
        }
        val current = workouts
        if (current == null) {
            item {
                if (storageError) {
                    Button(onClick = ::loadWorkouts) { Text(stringResource(R.string.retry)) }
                } else {
                    CircularProgressIndicator()
                }
            }
            return@LazyColumn
        }

        val active = current.active
        if (active == null) {
            item {
                Button(
                    enabled = !pending,
                    onClick = {
                        runAction {
                            workouts = current.copy(active = repository.startOrResumeWorkout(localUser))
                        }
                    },
                ) { Text(stringResource(R.string.start_workout)) }
            }
        } else {
            item(key = "form-${active.id}") {
                SetForm(enabled = !pending) { set, onSaved ->
                    runAction {
                        val updated = repository.recordSet(localUser.id, active.id, set)
                        workouts = current.copy(active = updated)
                        onSaved()
                    }
                }
            }
            if (active.sets.isNotEmpty()) {
                item { SectionTitle(stringResource(R.string.recorded_sets)) }
                items(active.sets) { SetDetails(it) }
            }
            item {
                Button(
                    enabled = !pending && active.sets.isNotEmpty(),
                    onClick = {
                        runAction {
                            val completed = repository.completeWorkout(localUser.id, active.id)
                            workouts = Workouts(null, (listOf(completed) + current.history).distinctBy { it.id })
                            listState.requestScrollToItem(0)
                        }
                    },
                ) { Text(stringResource(R.string.complete_workout)) }
            }
        }

        item { SectionTitle(stringResource(R.string.history)) }
        if (current.history.isEmpty()) {
            item { Text(stringResource(R.string.empty_history)) }
        }
        current.history.forEachIndexed { index, workout ->
            item(key = workout.id) {
                val expanded = expandedWorkoutId == workout.id
                val status = stringResource(if (expanded) R.string.expanded else R.string.collapsed)
                OutlinedButton(
                    onClick = { expandedWorkoutId = if (expanded) null else workout.id },
                    modifier = Modifier.fillMaxWidth().semantics { stateDescription = status },
                ) {
                    Text(stringResource(R.string.history_workout, current.history.size - index))
                }
            }
            if (expandedWorkoutId == workout.id) {
                itemsIndexed(workout.sets, key = { setIndex, _ -> "${workout.id}/$setIndex" }) { _, set ->
                    SetDetails(set)
                }
            }
        }

        item { SectionTitle(stringResource(R.string.muscle_ranking)) }
        items(ranking, key = { "ranking-${it.muscleGroup.name}" }) { entry ->
            val muscle = stringResource(
                when (entry.muscleGroup) {
                    MuscleGroup.BICEPS -> R.string.muscle_biceps
                    MuscleGroup.TRICEPS -> R.string.muscle_triceps
                    MuscleGroup.CHEST -> R.string.muscle_chest
                    MuscleGroup.BACK -> R.string.muscle_back
                    MuscleGroup.SHOULDERS -> R.string.muscle_shoulders
                    MuscleGroup.LEGS -> R.string.muscle_legs
                    MuscleGroup.ABS -> R.string.muscle_abs
                }
            )
            Text(pluralStringResource(R.plurals.muscle_points, entry.points, muscle, entry.points))
        }
    }
}

@Composable
private fun SetForm(enabled: Boolean, onAdd: (ExerciseSet, () -> Unit) -> Unit) {
    val exercises = listOf(
        Exercise(
            "bench-press",
            stringResource(R.string.exercise_bench_press),
            setOf(MuscleGroup.CHEST, MuscleGroup.TRICEPS),
            primaryMuscleGroup = MuscleGroup.CHEST,
        ),
        Exercise("squat", stringResource(R.string.exercise_squat), setOf(MuscleGroup.LEGS)),
        Exercise(
            "row",
            stringResource(R.string.exercise_row),
            setOf(MuscleGroup.BACK, MuscleGroup.BICEPS),
            primaryMuscleGroup = MuscleGroup.BACK,
        ),
        Exercise("curl", stringResource(R.string.exercise_curl), setOf(MuscleGroup.BICEPS)),
        Exercise("triceps-extension", stringResource(R.string.exercise_triceps_extension), setOf(MuscleGroup.TRICEPS)),
        Exercise("shoulder-press", stringResource(R.string.exercise_shoulder_press), setOf(MuscleGroup.SHOULDERS)),
        Exercise("crunch", stringResource(R.string.exercise_crunch), setOf(MuscleGroup.ABS)),
    )
    var exerciseId by rememberSaveable { mutableStateOf<String?>(null) }
    var repetitionsText by rememberSaveable { mutableStateOf("") }
    var weightText by rememberSaveable { mutableStateOf("") }
    var submitted by rememberSaveable { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current
    val exercise = exercises.firstOrNull { it.id == exerciseId }
    val repetitions = repetitionsText.trim().toIntOrNull()?.takeIf { it > 0 }
    val weight = weightText.trim().takeIf(decimalWeight::matches)
        ?.replace(',', '.')?.toDoubleOrNull()?.takeIf { it.isFinite() }
    val repetitionsError = submitted && repetitions == null
    val weightError = submitted && weight == null

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionTitle(stringResource(R.string.active_workout))
        Box {
            OutlinedButton(enabled = enabled, onClick = { menuOpen = true }) {
                Text(exercise?.name ?: stringResource(R.string.choose_exercise))
            }
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                exercises.forEach { option ->
                    DropdownMenuItem(
                        text = { Text(option.name) },
                        onClick = {
                            exerciseId = option.id
                            menuOpen = false
                        },
                    )
                }
            }
        }
        if (submitted && exercise == null) {
            Text(stringResource(R.string.exercise_required), color = MaterialTheme.colorScheme.error)
        }
        OutlinedTextField(
            value = repetitionsText,
            onValueChange = { repetitionsText = it },
            label = { Text(stringResource(R.string.repetitions)) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.fillMaxWidth().testTag("repetitions"),
            enabled = enabled,
            singleLine = true,
            isError = repetitionsError,
            supportingText = if (repetitionsError) {
                { Text(stringResource(R.string.invalid_repetitions)) }
            } else null,
        )
        OutlinedTextField(
            value = weightText,
            onValueChange = { weightText = it },
            label = { Text(stringResource(R.string.weight_kg)) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            modifier = Modifier.fillMaxWidth().testTag("weight"),
            enabled = enabled,
            singleLine = true,
            isError = weightError,
            supportingText = if (weightError) {
                { Text(stringResource(R.string.invalid_weight)) }
            } else null,
        )
        Button(
            enabled = enabled,
            onClick = {
                submitted = true
                if (exercise != null && repetitions != null && weight != null) {
                    focusManager.clearFocus()
                    onAdd(ExerciseSet(exercise, repetitions, weight)) {
                        submitted = false
                        repetitionsText = ""
                        weightText = ""
                    }
                }
            },
        ) { Text(stringResource(R.string.add_set)) }
    }
}

@Composable
private fun SectionTitle(title: String) {
    Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
}

@Composable
private fun SetDetails(set: ExerciseSet) {
    val weight = BigDecimal.valueOf(set.weightKg).stripTrailingZeros().toPlainString().replace('.', ',')
    Text(pluralStringResource(R.plurals.workout_set, set.repetitions, set.exercise.name, set.repetitions, weight))
}
