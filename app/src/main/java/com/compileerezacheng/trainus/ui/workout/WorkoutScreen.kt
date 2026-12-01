package com.compileerezacheng.trainus.ui.workout

import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.compileerezacheng.trainus.R
import com.compileerezacheng.trainus.domain.CompletedWorkout
import com.compileerezacheng.trainus.domain.Exercise
import com.compileerezacheng.trainus.domain.ExerciseSet
import com.compileerezacheng.trainus.domain.MuscleRankingEntry
import com.compileerezacheng.trainus.domain.User
import com.compileerezacheng.trainus.domain.WorkoutSession
import com.compileerezacheng.trainus.domain.calculateMuscleRanking
import com.compileerezacheng.trainus.domain.repository.WorkoutRepository
import com.compileerezacheng.trainus.ui.components.BackButton
import com.compileerezacheng.trainus.ui.currentAppLocale
import com.compileerezacheng.trainus.ui.formatWeight
import com.compileerezacheng.trainus.ui.isDisplayed
import com.compileerezacheng.trainus.ui.muscleName
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private val localUser = User("local-profile", "Perfil local")
private val decimalWeight = Regex("[0-9]+([.,][0-9]*)?|[.,][0-9]+")

private data class Workouts(val active: WorkoutSession?, val history: List<CompletedWorkout>)

private enum class Destination(val label: Int) {
    TRAINING(R.string.tab_workout),
    HISTORY(R.string.tab_history),
    RANKING(R.string.tab_ranking),
}

internal enum class WorkoutPage { TRAINING, HISTORY }

@Composable
internal fun WorkoutScreen(
    repository: WorkoutRepository,
    user: User = localUser,
    page: WorkoutPage? = null,
    modifier: Modifier = Modifier,
) {
    var workouts by remember(repository, user.id) { mutableStateOf<Workouts?>(null) }
    var pending by remember(repository, user.id) { mutableStateOf(false) }
    var storageError by remember(repository, user.id) { mutableStateOf(false) }
    var selectedDestination by rememberSaveable { mutableStateOf(Destination.TRAINING) }
    val destination = when (page) {
        WorkoutPage.TRAINING -> Destination.TRAINING
        WorkoutPage.HISTORY -> Destination.HISTORY
        null -> selectedDestination
    }
    var expandedWorkoutId by rememberSaveable { mutableStateOf<String?>(null) }
    var editingExerciseId by rememberSaveable { mutableStateOf<String?>(null) }
    BackHandler(enabled = destination == Destination.HISTORY && editingExerciseId != null && !pending) {
        editingExerciseId = null
    }
    val scope = rememberCoroutineScope()
    val saveableStateHolder = rememberSaveableStateHolder()
    val history = workouts?.history.orEmpty()
    val ranking = remember(history, user.id) { calculateMuscleRanking(user, history) }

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
            repository.getActiveWorkout(user.id),
            repository.getWorkoutHistory(user.id),
        )
    }

    LaunchedEffect(repository) { loadWorkouts() }

    Column(modifier = modifier.fillMaxSize().imePadding()) {
        if (page == null) {
            Text(
                text = stringResource(R.string.app_name),
                style = MaterialTheme.typography.headlineMedium,
                modifier = Modifier.padding(start = 20.dp, top = 20.dp, end = 20.dp, bottom = 8.dp)
                    .semantics { heading() },
            )
            PrimaryTabRow(selectedTabIndex = selectedDestination.ordinal) {
                Destination.entries.forEach { tab ->
                    Tab(
                        selected = selectedDestination == tab,
                        onClick = { selectedDestination = tab },
                        text = { Text(stringResource(tab.label)) },
                        modifier = Modifier.testTag("tab-${tab.name}"),
                    )
                }
            }
        }
        if (storageError) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
                Text(stringResource(R.string.workout_storage_error), color = MaterialTheme.colorScheme.error)
                OutlinedButton(enabled = !pending, onClick = ::loadWorkouts) {
                    Text(stringResource(R.string.retry))
                }
            }
        }

        Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
            saveableStateHolder.SaveableStateProvider(destination.name) {
                val current = workouts
                if (current == null) {
                    if (!storageError) CircularProgressIndicator()
                } else {
                    when (destination) {
                        Destination.TRAINING -> TrainingContent(
                            active = current.active,
                            pending = pending,
                            onStart = {
                                runAction {
                                    workouts = current.copy(active = repository.startOrResumeWorkout(user))
                                }
                            },
                            onAddSet = { set, onSaved ->
                                runAction {
                                    workouts = current.copy(
                                        active = repository.recordSet(user.id, current.active!!.id, set),
                                    )
                                    onSaved()
                                }
                            },
                            onComplete = { afterCompletion ->
                                runAction {
                                    val completed = repository.completeWorkout(user.id, current.active!!.id)
                                    workouts = Workouts(
                                        active = null,
                                        history = (listOf(completed) + current.history).distinctBy { it.id },
                                    )
                                    afterCompletion()
                                }
                            },
                            modifier = Modifier.fillMaxSize(),
                        )

                        Destination.HISTORY -> HistoryContent(
                            history = current.history,
                            expandedWorkoutId = expandedWorkoutId,
                            editingExerciseId = editingExerciseId,
                            pending = pending,
                            onToggleWorkout = { id ->
                                expandedWorkoutId = if (expandedWorkoutId == id) null else id
                                editingExerciseId = null
                            },
                            onEditExercise = { editingExerciseId = it },
                            onCancelEdit = { editingExerciseId = null },
                            onSaveWorkout = { workoutId, sets ->
                                runAction {
                                    val updated = repository.updateCompletedWorkout(user.id, workoutId, sets)
                                    workouts = current.copy(
                                        history = current.history.map { if (it.id == workoutId) updated else it },
                                    )
                                    editingExerciseId = null
                                }
                            },
                            modifier = Modifier.fillMaxSize(),
                        )

                        Destination.RANKING -> RankingContent(ranking, Modifier.fillMaxSize())
                    }
                }
            }
        }
    }
}

@Composable
private fun TrainingContent(
    active: WorkoutSession?,
    pending: Boolean,
    onStart: () -> Unit,
    onAddSet: (ExerciseSet, () -> Unit) -> Unit,
    onComplete: (() -> Unit) -> Unit,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    LazyColumn(
        modifier = modifier.testTag("workouts"),
        state = listState,
        contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (active == null) {
            item {
                Button(enabled = !pending, onClick = onStart) {
                    Text(stringResource(R.string.start_workout))
                }
            }
        } else {
            item(key = "form-${active.id}") {
                SetForm(enabled = !pending, onAdd = onAddSet)
            }
            if (active.sets.isNotEmpty()) {
                item { SectionTitle(stringResource(R.string.recorded_sets)) }
                items(active.sets) { SetDetails(it) }
            }
            item {
                Button(
                    enabled = !pending && active.sets.isNotEmpty(),
                    onClick = { onComplete { listState.requestScrollToItem(0) } },
                ) { Text(stringResource(R.string.complete_workout)) }
            }
        }
    }
}

@Composable
private fun HistoryContent(
    history: List<CompletedWorkout>,
    expandedWorkoutId: String?,
    editingExerciseId: String?,
    pending: Boolean,
    onToggleWorkout: (String) -> Unit,
    onEditExercise: (String) -> Unit,
    onCancelEdit: () -> Unit,
    onSaveWorkout: (String, List<ExerciseSet>) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyColumn(
        modifier = modifier.testTag("history"),
        contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { SectionTitle(stringResource(R.string.history)) }
        if (history.isEmpty()) {
            item { Text(stringResource(R.string.empty_history)) }
        }
        history.forEachIndexed { index, workout ->
            item(key = workout.id) {
                val expanded = expandedWorkoutId == workout.id
                val status = stringResource(if (expanded) R.string.expanded else R.string.collapsed)
                OutlinedButton(
                    onClick = { onToggleWorkout(workout.id) },
                    modifier = Modifier.fillMaxWidth().semantics { stateDescription = status },
                ) {
                    Column {
                        Text(stringResource(R.string.history_workout, history.size - index))
                        workout.completedAtMillis?.let { timestamp ->
                    Text(DateFormat.getDateInstance(DateFormat.SHORT, currentAppLocale()).format(Date(timestamp)))
                        }
                    }
                }
            }
            if (expandedWorkoutId == workout.id) {
                val exercises = workout.sets.groupBy { it.exercise.id }.entries.toList()
                items(exercises, key = { "${workout.id}/exercise/${it.key}" }) { (exerciseId, sets) ->
                    val exerciseName = localizedExerciseName(sets.first().exercise)
                    val editing = editingExerciseId == exerciseId
                    val editDescription = stringResource(R.string.edit_exercise_description, exerciseName)
                    OutlinedCard(Modifier.fillMaxWidth().testTag("history-exercise-$exerciseId")) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(exerciseName, style = MaterialTheme.typography.titleMedium)
                                    Text(
                                        pluralStringResource(R.plurals.body_series, sets.size, sets.size),
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                }
                                if (!editing) {
                                    TextButton(
                                        onClick = { onEditExercise(exerciseId) },
                                        enabled = !pending && editingExerciseId == null,
                                        modifier = Modifier.testTag("edit-exercise-$exerciseId")
                                            .semantics { contentDescription = editDescription },
                                    ) { Text(stringResource(R.string.edit_exercise)) }
                                }
                            }
                            if (editing) {
                                WorkoutExerciseEditor(
                                    workout = workout,
                                    exerciseId = exerciseId,
                                    pending = pending,
                                    onSave = { onSaveWorkout(workout.id, it) },
                                    onCancel = onCancelEdit,
                                )
                            } else {
                                sets.forEachIndexed { setIndex, set -> SetDetails(set, historyNumber = setIndex + 1) }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RankingContent(ranking: List<MuscleRankingEntry>, modifier: Modifier) {
    LazyColumn(
        modifier = modifier.testTag("ranking"),
        contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { SectionTitle(stringResource(R.string.muscle_ranking)) }
        items(ranking.filter(MuscleRankingEntry::isDisplayed), key = { "ranking-${it.muscleGroup.name}" }) { entry ->
            val muscle = stringResource(muscleName(entry.muscleGroup))
            Text(pluralStringResource(R.plurals.muscle_points, entry.points, muscle, entry.points))
        }
    }
}

private data class EditableSet(
    val exerciseId: String,
    val repetitions: String,
    val weight: String,
    val originalIndex: Int? = null,
)

private val editableSetsSaver = listSaver<List<EditableSet>, Any>(
    save = { rows ->
        rows.flatMap { listOf(it.exerciseId, it.repetitions, it.weight, it.originalIndex ?: -1) }
    },
    restore = { values ->
        values.chunked(4).map { (exerciseId, repetitions, weight, index) ->
            EditableSet(exerciseId as String, repetitions as String, weight as String, (index as Int).takeIf { it >= 0 })
        }
    },
)

private fun EditableSet.toExerciseSet(exercises: List<Exercise>, original: Exercise?): ExerciseSet? {
    val exercise = original?.takeIf { it.id == exerciseId }
        ?: exercises.firstOrNull { it.id == exerciseId }
        ?: return null
    val repetitions = repetitions.trim().toIntOrNull()?.takeIf { it > 0 } ?: return null
    val weight = weight.trim().takeIf(decimalWeight::matches)
        ?.replace(',', '.')?.toDoubleOrNull()?.takeIf { it.isFinite() } ?: return null
    return ExerciseSet(exercise, repetitions, weight)
}

@Composable
private fun WorkoutExerciseEditor(
    workout: CompletedWorkout,
    exerciseId: String,
    pending: Boolean,
    onSave: (List<ExerciseSet>) -> Unit,
    onCancel: () -> Unit,
) {
    val exercises = (workout.sets.map { it.exercise } + exerciseOptions()).distinctBy { it.id }
    val locale = currentAppLocale()
    var rows by rememberSaveable(workout.id, exerciseId, stateSaver = editableSetsSaver) {
        mutableStateOf(
            workout.sets.mapIndexedNotNull { index, set ->
                if (set.exercise.id == exerciseId) {
                    EditableSet(exerciseId, set.repetitions.toString(), formatWeight(set.weightKg, locale), index)
                } else null
            },
        )
    }
    var submitted by rememberSaveable(workout.id, exerciseId) { mutableStateOf(false) }
    var pickerRow by rememberSaveable(workout.id, exerciseId) { mutableStateOf<Int?>(null) }
    val parsed = rows.map { row ->
        row.toExerciseSet(exercises, row.originalIndex?.let { workout.sets[it].exercise })
    }
    val wouldBeEmpty = rows.isEmpty() && workout.sets.all { it.exercise.id == exerciseId }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        rows.forEachIndexed { index, row ->
            Text(stringResource(R.string.workout_set_number, index + 1), style = MaterialTheme.typography.titleSmall)
            OutlinedButton(enabled = !pending, onClick = { pickerRow = index }) {
                Text(exercises.firstOrNull { it.id == row.exerciseId }?.let { localizedExerciseName(it) }
                    ?: stringResource(R.string.choose_exercise))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = row.repetitions,
                    onValueChange = { value -> rows = rows.toMutableList().also { it[index] = row.copy(repetitions = value) } },
                    label = { Text(stringResource(R.string.repetitions)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f).testTag("edit-repetitions-$index"),
                    enabled = !pending,
                    singleLine = true,
                    isError = submitted && row.repetitions.trim().toIntOrNull()?.let { it > 0 } != true,
                )
                OutlinedTextField(
                    value = row.weight,
                    onValueChange = { value -> rows = rows.toMutableList().also { it[index] = row.copy(weight = value) } },
                    label = { Text(stringResource(R.string.weight_kg)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.weight(1f).testTag("edit-weight-$index"),
                    enabled = !pending,
                    singleLine = true,
                    isError = submitted && row.weight.trim().takeIf(decimalWeight::matches)
                        ?.replace(',', '.')?.toDoubleOrNull()?.takeIf { it.isFinite() } == null,
                )
            }
            TextButton(
                enabled = !pending,
                modifier = Modifier.testTag("remove-set-$index"),
                onClick = { rows = rows.filterIndexed { rowIndex, _ -> rowIndex != index } },
            ) { Text(stringResource(R.string.remove_set)) }
        }
        if (submitted && wouldBeEmpty) {
            Text(stringResource(R.string.workout_requires_set), color = MaterialTheme.colorScheme.error)
        }
        OutlinedButton(enabled = !pending, onClick = {
            rows = rows + EditableSet(exerciseId, "", "")
        }) { Text(stringResource(R.string.add_set)) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                enabled = !pending,
                modifier = Modifier.testTag("save-workout"),
                onClick = {
                    submitted = true
                    if (!wouldBeEmpty && parsed.all { it != null }) {
                        val changes = rows.map { it.originalIndex }.zip(parsed.filterNotNull())
                        val replacements = changes.toMap()
                        val added = changes.filter { (index, _) -> index == null }.map { (_, set) -> set }
                        val lastGroupIndex = workout.sets.indexOfLast { it.exercise.id == exerciseId }
                        val updated = buildList {
                            workout.sets.forEachIndexed { index, set ->
                                if (set.exercise.id == exerciseId) replacements[index]?.let { add(it) }
                                else add(set)
                                if (index == lastGroupIndex) addAll(added)
                            }
                        }
                        onSave(updated)
                    }
                },
            ) { Text(stringResource(R.string.save)) }
        BackButton(R.string.back_to_history, onCancel, enabled = !pending)
        }
    }
    pickerRow?.let { index ->
        ExercisePicker(exercises, onDismiss = { pickerRow = null }) { selected ->
            rows = rows.mapIndexed { rowIndex, row ->
                if (rowIndex == index) row.copy(exerciseId = selected.id) else row
            }
            pickerRow = null
        }
    }
}

@Composable
private fun SetForm(enabled: Boolean, onAdd: (ExerciseSet, () -> Unit) -> Unit) {
    val exercises = exerciseOptions()
    var exerciseId by rememberSaveable { mutableStateOf<String?>(null) }
    var repetitionsText by rememberSaveable { mutableStateOf("") }
    var weightText by rememberSaveable { mutableStateOf("") }
    var submitted by rememberSaveable { mutableStateOf(false) }
    var pickerOpen by rememberSaveable { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current
    val exercise = exercises.firstOrNull { it.id == exerciseId }
    val repetitions = repetitionsText.trim().toIntOrNull()?.takeIf { it > 0 }
    val weight = weightText.trim().takeIf(decimalWeight::matches)
        ?.replace(',', '.')?.toDoubleOrNull()?.takeIf { it.isFinite() }
    val repetitionsError = submitted && repetitions == null
    val weightError = submitted && weight == null

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionTitle(stringResource(R.string.active_workout))
        OutlinedButton(
            enabled = enabled,
            onClick = {
                focusManager.clearFocus()
                pickerOpen = true
            },
            modifier = Modifier.testTag("exercise"),
        ) {
            Text(exercise?.name ?: stringResource(R.string.choose_exercise))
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
                    }
                }
            },
        ) { Text(stringResource(R.string.add_set)) }
    }
    if (pickerOpen) {
        ExercisePicker(exercises, onDismiss = { pickerOpen = false }) { selected ->
            if (exerciseId != selected.id) {
                exerciseId = selected.id
                repetitionsText = ""
                weightText = ""
                submitted = false
            }
            pickerOpen = false
        }
    }
}

@Composable
private fun SectionTitle(title: String) {
    Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
}

@Composable
private fun SetDetails(set: ExerciseSet, historyNumber: Int? = null) {
    val weight = formatWeight(set.weightKg, currentAppLocale())
    Text(
        if (historyNumber == null) {
            pluralStringResource(R.plurals.workout_set, set.repetitions, localizedExerciseName(set.exercise), set.repetitions, weight)
        } else {
            pluralStringResource(R.plurals.history_set, set.repetitions, historyNumber, set.repetitions, weight)
        },
    )
}
