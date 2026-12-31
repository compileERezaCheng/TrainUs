package com.compileerezacheng.trainus.ui.workout

import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Surface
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

private val localUser = User("local-profile", "Perfil local")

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
    onProgressChanged: () -> Unit = {},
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
    BackHandler(enabled = destination == Destination.HISTORY && expandedWorkoutId != null) {
        if (!pending) {
            if (editingExerciseId != null) editingExerciseId = null
            else expandedWorkoutId = null
        }
    }
    val scope = rememberCoroutineScope()
    val saveableStateHolder = rememberSaveableStateHolder()
    val history = workouts?.history.orEmpty()
    val ranking = remember(history, user.id) { calculateMuscleRanking(user, history) }

    fun runAction(action: suspend () -> Unit) {
        if (pending) return
        pending = true
        storageError = false
        // The follow-up changes touch focus and scrolling, which only work on the main thread.
        scope.launch(Dispatchers.Main) {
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

    LaunchedEffect(repository, user.id) { loadWorkouts() }

    Column(modifier = modifier.fillMaxSize().imePadding()) {
        if (page == null) {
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
                            history = current.history,
                            onStart = { onStarted ->
                                runAction {
                                    workouts = current.copy(active = repository.startOrResumeWorkout(user))
                                    onStarted()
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
                            onUpdateSets = { sets, onSaved ->
                                runAction {
                                    workouts = current.copy(
                                        active = repository.updateActiveSets(user.id, current.active!!.id, sets),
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
                                    onProgressChanged()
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
                                    onProgressChanged()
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
    history: List<CompletedWorkout>,
    pending: Boolean,
    onStart: (() -> Unit) -> Unit,
    onAddSet: (ExerciseSet, () -> Unit) -> Unit,
    onUpdateSets: (List<ExerciseSet>, () -> Unit) -> Unit,
    onComplete: (() -> Unit) -> Unit,
    modifier: Modifier = Modifier,
) {
    val exercises = (exerciseOptions() + active?.sets.orEmpty().map { it.exercise }).distinctBy { it.id }
    val locale = currentAppLocale()
    val focusManager = LocalFocusManager.current
    val listState = rememberLazyListState()
    val setForm = remember { BringIntoViewRequester() }
    var chosenExerciseId by rememberSaveable { mutableStateOf<String?>(null) }
    var pickerOpen by rememberSaveable { mutableStateOf(false) }
    var editedIndex by rememberSaveable { mutableStateOf<Int?>(null) }
    // Until a field is touched it suggests the previous set, or the first one of the last workout.
    var repetitionsDraft by rememberSaveable { mutableStateOf<String?>(null) }
    var weightDraft by rememberSaveable { mutableStateOf<String?>(null) }
    var submitted by rememberSaveable { mutableStateOf(false) }

    fun resetForm() {
        focusManager.clearFocus()
        editedIndex = null
        repetitionsDraft = null
        weightDraft = null
        submitted = false
    }

    fun openExercise(id: String) {
        resetForm()
        chosenExerciseId = id
    }

    if (pickerOpen) {
        ExercisePicker(exercises, history, onDismiss = { pickerOpen = false }) { selected ->
            if (active == null) onStart { openExercise(selected.id) }
            else openExercise(selected.id)
            pickerOpen = false
        }
    }
    if (active == null) {
        Box(modifier, contentAlignment = Alignment.Center) {
            FilledIconButton(enabled = !pending, onClick = { pickerOpen = true }, modifier = Modifier.size(56.dp)) {
                Icon(painterResource(R.drawable.ic_workout), contentDescription = stringResource(R.string.start_workout))
            }
        }
        return
    }

    val openId = chosenExerciseId ?: active.sets.lastOrNull()?.exercise?.id
    val openExercise = exercises.firstOrNull { it.id == openId }
    val groups = active.sets.withIndex().groupBy { it.value.exercise.id }.toMutableMap()
    if (openExercise != null) groups.getOrPut(openExercise.id) { emptyList() }
    val openSets = groups[openId].orEmpty()
    val edited = openSets.firstOrNull { it.index == editedIndex }
    val openPosition = groups.keys.indexOf(openId)

    LaunchedEffect(openId, openSets.size, edited?.index) {
        if (openPosition < 0) return@LaunchedEffect
        val item = openPosition + 1
        if (listState.layoutInfo.visibleItemsInfo.none { it.index == item }) listState.scrollToItem(item)
        setForm.bringIntoView()
    }

    Column(modifier) {
        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth().testTag("workouts"),
            state = listState,
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "title") { SectionTitle(stringResource(R.string.active_workout)) }
            items(groups.entries.toList(), key = { it.key }) { (id, sets) ->
                val exercise = if (id == openId) openExercise!! else sets.first().value.exercise
                if (id != openId) {
                    Card(
                        onClick = { openExercise(id) },
                        enabled = !pending,
                        modifier = Modifier.fillMaxWidth().testTag("workout-exercise-$id"),
                    ) {
                        ExerciseHeading(
                            exercise,
                            pluralStringResource(R.plurals.body_series, sets.size, sets.size),
                            Modifier.padding(12.dp),
                        )
                    }
                    return@items
                }
                val previous = lastSets(history, id)
                val suggested = edited?.value ?: sets.lastOrNull()?.value ?: previous.firstOrNull()
                val repetitionsText = repetitionsDraft ?: suggested?.repetitions?.toString().orEmpty()
                val weightText = weightDraft ?: suggested?.let { formatWeight(it.weightKg, locale) }.orEmpty()
                Card(Modifier.fillMaxWidth().testTag("workout-exercise-$id")) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        ExerciseHeading(
                            exercise,
                            if (previous.isEmpty()) stringResource(R.string.no_records_yet)
                            else stringResource(R.string.last_time, previous.map { setLabel(it) }.joinToString(" · ")),
                        )
                        sets.forEachIndexed { number, (index, set) ->
                            WorkoutSetRow(number + 1, set, selected = index == edited?.index, enabled = !pending) {
                                val reopen = index != edited?.index
                                resetForm()
                                if (reopen) editedIndex = index
                            }
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        Column(
                            Modifier.bringIntoViewRequester(setForm),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            WorkoutSetInputs(
                                repetitionsText = repetitionsText,
                                weightText = weightText,
                                enabled = !pending,
                                showErrors = submitted,
                                onRepetitionsChange = { repetitionsDraft = it },
                                onWeightChange = { weightDraft = it },
                            )
                            if (edited != null) {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    TextButton(
                                        enabled = !pending,
                                        onClick = {
                                            onUpdateSets(active.sets.filterIndexed { index, _ -> index != edited.index }) {
                                                openExercise(id)
                                            }
                                        },
                                        modifier = Modifier.testTag("delete-set"),
                                    ) { Text(stringResource(R.string.delete_set), color = MaterialTheme.colorScheme.error) }
                                    TextButton(enabled = !pending, onClick = ::resetForm) {
                                        Text(stringResource(R.string.cancel))
                                    }
                                }
                            }
                            Button(
                                enabled = !pending,
                                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("save-set"),
                                onClick = {
                                    val repetitions = parseRepetitions(repetitionsText)
                                    val weight = parseWeight(weightText)
                                    if (repetitions == null || weight == null) {
                                        submitted = true
                                    } else if (edited == null) {
                                        onAddSet(ExerciseSet(exercise, repetitions, weight)) { openExercise(id) }
                                    } else {
                                        val set = edited.value.copy(repetitions = repetitions, weightKg = weight)
                                        onUpdateSets(active.sets.mapIndexed { index, old -> if (index == edited.index) set else old }) {
                                            openExercise(id)
                                        }
                                    }
                                },
                            ) {
                                Text(
                                    if (edited == null) stringResource(R.string.register_set, sets.size + 1)
                                    else stringResource(R.string.save_set, sets.indexOf(edited) + 1),
                                )
                            }
                        }
                    }
                }
            }
            item(key = "add") {
                OutlinedButton(
                    enabled = !pending,
                    onClick = {
                        focusManager.clearFocus()
                        pickerOpen = true
                    },
                    modifier = Modifier.fillMaxWidth().testTag("add-exercise"),
                ) { Text("+ " + stringResource(R.string.add_exercise)) }
            }
        }
        Surface(color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(
                enabled = !pending && active.sets.isNotEmpty(),
                onClick = {
                    onComplete {
                        resetForm()
                        chosenExerciseId = null
                        listState.requestScrollToItem(0)
                    }
                },
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            ) { Text(stringResource(R.string.complete_workout)) }
        }
    }
}

@Composable
private fun WorkoutSetRow(number: Int, set: ExerciseSet, selected: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        selected = selected,
        onClick = onClick,
        enabled = enabled,
        shape = MaterialTheme.shapes.small,
        color = if (selected) colors.secondaryContainer else colors.surfaceContainerLow,
        border = if (selected) BorderStroke(1.dp, colors.primary) else null,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            Modifier.heightIn(min = 48.dp).padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("$number", color = colors.onSurfaceVariant)
            Text(setLabel(set), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            Text(
                stringResource(R.string.edit_exercise),
                color = colors.onSurfaceVariant,
                style = MaterialTheme.typography.labelMedium,
            )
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
    val historyListState = rememberLazyListState()
    val selectedWorkout = history.firstOrNull { it.id == expandedWorkoutId }
    if (selectedWorkout != null) {
        val detailListState = rememberLazyListState()
        if (editingExerciseId != null && selectedWorkout.sets.any { it.exercise.id == editingExerciseId }) {
            WorkoutExerciseEditor(
                workout = selectedWorkout,
                exerciseId = editingExerciseId,
                pending = pending,
                onSave = { onSaveWorkout(selectedWorkout.id, it) },
                onCancel = onCancelEdit,
                modifier = modifier,
            )
        } else {
            HistoryDetail(
                workout = selectedWorkout,
                number = history.size - history.indexOf(selectedWorkout),
                onBack = { onToggleWorkout(selectedWorkout.id) },
                onEditExercise = onEditExercise,
                listState = detailListState,
                modifier = modifier,
            )
        }
        return
    }

    LazyColumn(
        modifier = modifier.testTag("history"),
        state = historyListState,
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { SectionTitle(stringResource(R.string.history)) }
        if (history.isEmpty()) {
            item { Text(stringResource(R.string.empty_history)) }
        }
        history.forEachIndexed { index, workout ->
            item(key = workout.id) {
                Card(
                    onClick = { onToggleWorkout(workout.id) },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                stringResource(R.string.history_workout, history.size - index),
                                style = MaterialTheme.typography.titleMedium,
                            )
                            WorkoutDate(workout)
                        }
                        Text(
                            pluralStringResource(R.plurals.body_series, workout.sets.size, workout.sets.size),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HistoryDetail(
    workout: CompletedWorkout,
    number: Int,
    onBack: () -> Unit,
    onEditExercise: (String) -> Unit,
    listState: LazyListState,
    modifier: Modifier,
) {
    val exercises = workout.sets.groupBy { it.exercise.id }.entries.toList()
    Column(modifier) {
        Row(Modifier.fillMaxWidth().padding(end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            BackButton(R.string.back_to_history, onBack)
            Column {
                SectionTitle(stringResource(R.string.history_workout, number))
                WorkoutDate(workout)
            }
        }
        LazyColumn(
            modifier = Modifier.fillMaxWidth().weight(1f).testTag("history"),
            state = listState,
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(exercises, key = { it.key }) { (exerciseId, sets) ->
                val exerciseName = localizedExerciseName(sets.first().exercise)
                Card(Modifier.fillMaxWidth().testTag("history-exercise-$exerciseId")) {
                    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(exerciseName, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    pluralStringResource(R.plurals.body_series, sets.size, sets.size),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            IconButton(
                                onClick = { onEditExercise(exerciseId) },
                                modifier = Modifier.testTag("edit-exercise-$exerciseId"),
                            ) {
                                Icon(
                                    painterResource(R.drawable.ic_edit),
                                    contentDescription = stringResource(R.string.edit_exercise_description, exerciseName),
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        sets.forEachIndexed { index, set -> SetDetails(set, historyNumber = index + 1) }
                    }
                }
            }
        }
    }
}

@Composable
private fun WorkoutDate(workout: CompletedWorkout) {
    workout.completedAtMillis?.let { timestamp ->
        Text(
            DateFormat.getDateInstance(DateFormat.MEDIUM, currentAppLocale()).format(Date(timestamp)),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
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
    val repetitions = parseRepetitions(repetitions) ?: return null
    val weight = parseWeight(weight) ?: return null
    return ExerciseSet(exercise, repetitions, weight)
}

@Composable
private fun WorkoutExerciseEditor(
    workout: CompletedWorkout,
    exerciseId: String,
    pending: Boolean,
    onSave: (List<ExerciseSet>) -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier,
) {
    val exercises = (workout.sets.map { it.exercise } + exerciseOptions()).distinctBy { it.id }
    val exerciseName = localizedExerciseName(workout.sets.first { it.exercise.id == exerciseId }.exercise)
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
    var activeRow by rememberSaveable(workout.id, exerciseId) { mutableStateOf<Int?>(0) }
    val listState = rememberLazyListState()
    val focusManager = LocalFocusManager.current
    val parsed = rows.map { row ->
        row.toExerciseSet(exercises, row.originalIndex?.let { workout.sets[it].exercise })
    }
    val wouldBeEmpty = rows.isEmpty() && workout.sets.all { it.exercise.id == exerciseId }

    fun updateRow(index: Int, row: EditableSet) {
        rows = rows.toMutableList().also { it[index] = row }
    }

    Column(modifier) {
        Row(Modifier.fillMaxWidth().padding(end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            BackButton(R.string.cancel, onCancel, enabled = !pending)
            SectionTitle(stringResource(R.string.edit_exercise_description, exerciseName))
        }
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxWidth().weight(1f).testTag("history-editor"),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(rows.size) { index ->
                val row = rows[index]
                val expanded = activeRow == index
                val status = stringResource(if (expanded) R.string.expanded else R.string.collapsed)
                val changedExercise = exercises.firstOrNull { it.id == row.exerciseId && it.id != exerciseId }
                Card(Modifier.fillMaxWidth()) {
                    Surface(
                        onClick = {
                            focusManager.clearFocus()
                            activeRow = if (expanded) null else index
                        },
                        enabled = !pending,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.fillMaxWidth().testTag("edit-set-$index")
                            .semantics { stateDescription = status },
                    ) {
                        Column(
                            Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            val set = parsed[index]
                            if (!expanded && set != null) SetDetails(set, historyNumber = index + 1)
                            else Text(
                                stringResource(R.string.workout_set_number, index + 1),
                                style = MaterialTheme.typography.titleSmall,
                            )
                            if (!expanded && changedExercise != null) {
                                Text(localizedExerciseName(changedExercise), style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                    if (expanded) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            WorkoutSetInputs(
                                repetitionsText = row.repetitions,
                                weightText = row.weight,
                                enabled = !pending,
                                showErrors = submitted,
                                onRepetitionsChange = { updateRow(index, row.copy(repetitions = it)) },
                                onWeightChange = { updateRow(index, row.copy(weight = it)) },
                                editIndex = index,
                            )
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                TextButton(
                                    enabled = !pending,
                                    onClick = { pickerRow = index },
                                    modifier = Modifier.weight(1f, fill = false),
                                ) {
                                    Text(changedExercise?.let { localizedExerciseName(it) } ?: stringResource(R.string.change_exercise))
                                }
                                TextButton(
                                    enabled = !pending,
                                    modifier = Modifier.weight(1f, fill = false).testTag("remove-set-$index"),
                                    onClick = {
                                        focusManager.clearFocus()
                                        rows = rows.filterIndexed { rowIndex, _ -> rowIndex != index }
                                        activeRow = null
                                    },
                                ) { Text(stringResource(R.string.remove_set)) }
                            }
                        }
                    }
                }
            }
        }
        Surface(color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                if (submitted && wouldBeEmpty) {
                    Text(stringResource(R.string.workout_requires_set), color = MaterialTheme.colorScheme.error)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(enabled = !pending, modifier = Modifier.weight(1f), onClick = {
                        val newIndex = rows.size
                        rows = rows + EditableSet(exerciseId, "", "")
                        activeRow = newIndex
                        listState.requestScrollToItem(newIndex)
                    }) { Text(stringResource(R.string.add_set)) }
                    Button(
                        enabled = !pending,
                        modifier = Modifier.weight(1f).testTag("save-workout"),
                        onClick = {
                            focusManager.clearFocus()
                            submitted = true
                            val invalidRow = parsed.indexOfFirst { it == null }
                            if (invalidRow >= 0) {
                                activeRow = invalidRow
                                listState.requestScrollToItem(invalidRow)
                            } else if (!wouldBeEmpty) {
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
                }
            }
        }
    }
    pickerRow?.let { index ->
        ExercisePicker(exercises, emptyList(), onDismiss = { pickerRow = null }) { selected ->
            rows = rows.mapIndexed { rowIndex, row ->
                if (rowIndex == index) row.copy(exerciseId = selected.id) else row
            }
            pickerRow = null
        }
    }
}

@Composable
private fun SectionTitle(title: String) {
    Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
}

@Composable
private fun SetDetails(set: ExerciseSet, historyNumber: Int) {
    val weight = formatWeight(set.weightKg, currentAppLocale())
    Text(
        pluralStringResource(R.plurals.history_set, set.repetitions, historyNumber, set.repetitions, weight),
        style = MaterialTheme.typography.bodyMedium,
    )
}
