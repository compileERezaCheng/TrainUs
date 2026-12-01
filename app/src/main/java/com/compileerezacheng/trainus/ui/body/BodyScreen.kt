package com.compileerezacheng.trainus.ui.body

import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.compileerezacheng.trainus.R
import com.compileerezacheng.trainus.data.LocalWorkoutRepository
import com.compileerezacheng.trainus.domain.MuscleGroup
import com.compileerezacheng.trainus.domain.MuscleRank
import com.compileerezacheng.trainus.domain.MuscleRankingEntry
import com.compileerezacheng.trainus.domain.User
import com.compileerezacheng.trainus.domain.calculateMuscleRanking
import com.compileerezacheng.trainus.ui.currentAppLocale
import com.compileerezacheng.trainus.ui.formatWeight
import com.compileerezacheng.trainus.ui.isDisplayed
import com.compileerezacheng.trainus.ui.muscleName
import kotlinx.coroutines.CancellationException

private enum class BodyFigure(val label: Int, val frontImage: Int, val backImage: Int) {
    MALE(R.string.body_male, R.drawable.anatomy_male_front, R.drawable.anatomy_male_back),
    FEMALE(R.string.body_female, R.drawable.anatomy_female_front, R.drawable.anatomy_female_back),
}

private enum class BodySide(val label: Int, val defaultMuscle: MuscleGroup) {
    FRONT(R.string.body_front, MuscleGroup.CHEST),
    BACK(R.string.body_back, MuscleGroup.LATS),
}

private enum class LabelSide { LEFT, RIGHT }

private data class Hotspot(
    val group: MuscleGroup,
    val imagePosition: Offset,
    val labelSide: LabelSide,
    val labelHeight: Float,
)

private val frontHotspots = listOf(
    Hotspot(MuscleGroup.SHOULDERS, Offset(.27f, .22f), LabelSide.LEFT, .19f),
    Hotspot(MuscleGroup.CHEST, Offset(.40f, .26f), LabelSide.LEFT, .38f),
    Hotspot(MuscleGroup.QUADRICEPS, Offset(.38f, .59f), LabelSide.LEFT, .68f),
    Hotspot(MuscleGroup.BICEPS, Offset(.75f, .31f), LabelSide.RIGHT, .29f),
    Hotspot(MuscleGroup.ABS, Offset(.51f, .37f), LabelSide.RIGHT, .46f),
    Hotspot(MuscleGroup.FOREARMS, Offset(.82f, .41f), LabelSide.RIGHT, .65f),
)

private val backHotspots = listOf(
    Hotspot(MuscleGroup.TRAPS, Offset(.47f, .19f), LabelSide.LEFT, .14f),
    Hotspot(MuscleGroup.UPPER_BACK, Offset(.35f, .245f), LabelSide.LEFT, .31f),
    Hotspot(MuscleGroup.LATS, Offset(.40f, .33f), LabelSide.LEFT, .47f),
    Hotspot(MuscleGroup.HAMSTRINGS, Offset(.39f, .62f), LabelSide.LEFT, .64f),
    Hotspot(MuscleGroup.CALVES, Offset(.34f, .78f), LabelSide.LEFT, .81f),
    Hotspot(MuscleGroup.TRICEPS, Offset(.76f, .31f), LabelSide.RIGHT, .25f),
    Hotspot(MuscleGroup.FOREARMS, Offset(.82f, .41f), LabelSide.RIGHT, .42f),
    Hotspot(MuscleGroup.LOWER_BACK, Offset(.52f, .39f), LabelSide.RIGHT, .58f),
    Hotspot(MuscleGroup.GLUTES, Offset(.60f, .48f), LabelSide.RIGHT, .75f),
)

private val figureHeight = 420.dp
private const val imageAspectRatio = 430f / 780f

private fun fittedPosition(position: Offset, width: Float, height: Float): Offset {
    val imageWidth = minOf(width, height * imageAspectRatio)
    val imageHeight = imageWidth / imageAspectRatio
    return Offset(
        (width - imageWidth) / 2 + imageWidth * position.x,
        (height - imageHeight) / 2 + imageHeight * position.y,
    )
}

@Composable
internal fun BodyScreen(user: User, repository: LocalWorkoutRepository, context: Context) {
    val preferences = remember(user.id) { context.getSharedPreferences("body-${user.id}", Context.MODE_PRIVATE) }
    var figure by rememberSaveable(user.id) {
        mutableStateOf(runCatching { BodyFigure.valueOf(preferences.getString("figure", "MALE")!!) }.getOrDefault(BodyFigure.MALE))
    }
    var side by rememberSaveable(user.id) {
        mutableStateOf(runCatching { BodySide.valueOf(preferences.getString("side", "FRONT")!!) }.getOrDefault(BodySide.FRONT))
    }
    var selected by rememberSaveable(user.id) { mutableStateOf(MuscleGroup.CHEST) }
    var showRanks by rememberSaveable(user.id) { mutableStateOf(false) }
    var workouts by remember(user.id) { mutableStateOf<List<com.compileerezacheng.trainus.domain.CompletedWorkout>?>(null) }
    var loadError by remember(user.id) { mutableStateOf(false) }
    LaunchedEffect(user.id) {
        try {
            workouts = repository.getWorkoutHistory(user.id)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            loadError = true
        }
    }
    val ranking = remember(workouts, user) {
        calculateMuscleRanking(user, workouts.orEmpty()).filter(MuscleRankingEntry::isDisplayed)
    }
    val rankingByGroup = remember(ranking) { ranking.associateBy { it.muscleGroup } }
    val hotspots = if (side == BodySide.FRONT) frontHotspots else backHotspots
    val selectedOnSide = selected.takeIf { group ->
        hotspots.any { it.group == group } ||
            group == MuscleGroup.BACK && side == BodySide.BACK ||
            group == MuscleGroup.LEGS && side == BodySide.FRONT
    } ?: side.defaultMuscle
    val entry = rankingByGroup[selectedOnSide]
    val figureDescription = "${stringResource(figure.label)}, ${stringResource(side.label)}. ${stringResource(R.string.body_touch_help)}"
    val marker = MaterialTheme.colorScheme.primary
    val markerOutline = MaterialTheme.colorScheme.onPrimary

    fun showSide(option: BodySide) {
        side = option
        preferences.edit().putString("side", option.name).apply()
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.body_title), Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall)
            IconButton(onClick = { showRanks = true }, enabled = workouts != null, modifier = Modifier.testTag("rank-guide")) {
                Icon(painterResource(R.drawable.ic_ranks), contentDescription = stringResource(R.string.rank_guide))
            }
        }
        if (workouts == null) {
            if (loadError) {
                Text(stringResource(R.string.body_load_failed), color = MaterialTheme.colorScheme.error)
            } else {
                CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally))
            }
            return@Column
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BodyFigure.entries.forEach { option ->
                if (figure == option) Button(onClick = {}) { Text(stringResource(option.label)) }
                else OutlinedButton(onClick = {
                    figure = option
                    preferences.edit().putString("figure", option.name).apply()
                }) { Text(stringResource(option.label)) }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BodySide.entries.forEach { option ->
                val sideModifier = Modifier.testTag("body-side-${option.name}")
                if (side == option) Button(onClick = {}, modifier = sideModifier) { Text(stringResource(option.label)) }
                else OutlinedButton(onClick = {
                    showSide(option)
                    selected = option.defaultMuscle
                }, modifier = sideModifier) { Text(stringResource(option.label)) }
            }
        }
        Text(stringResource(R.string.body_touch_help), style = MaterialTheme.typography.bodyMedium)
        Row(
            Modifier.align(Alignment.CenterHorizontally).widthIn(max = 560.dp).fillMaxWidth().height(figureHeight),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FigureLabelColumn(
                Modifier.weight(1f).fillMaxHeight(), rankingByGroup, hotspots.filter { it.labelSide == LabelSide.LEFT },
            ) { selected = it }
            Box(Modifier.weight(2.35f).fillMaxHeight()) {
                Image(
                    painter = painterResource(if (side == BodySide.FRONT) figure.frontImage else figure.backImage),
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.matchParentSize().testTag("body-art-${figure.name}-${side.name}"),
                )
                Canvas(
                    modifier = Modifier.matchParentSize()
                        .testTag("body-figure")
                        .semantics { contentDescription = figureDescription }
                        .pointerInput(user.id, hotspots) {
                            detectTapGestures { tap ->
                                val width = size.width.toFloat()
                                val height = size.height.toFloat()
                                val hit = hotspots
                                    .map { it to (tap - fittedPosition(it.imagePosition, width, height)).getDistanceSquared() }
                                    .minByOrNull { (_, distance) -> distance }
                                val reach = 28.dp.toPx()
                                if (hit != null && hit.second <= reach * reach) selected = hit.first.group
                            }
                        },
                ) {
                    hotspots.forEach { spot ->
                        val center = fittedPosition(spot.imagePosition, size.width, size.height)
                        val labelX = if (spot.labelSide == LabelSide.LEFT) 0f else size.width
                        val highlighted = spot.group == selectedOnSide
                        val radius = if (highlighted) 7.dp.toPx() else 5.dp.toPx()
                        drawLine(
                            marker.copy(alpha = if (highlighted) .90f else .62f),
                            center,
                            Offset(labelX, size.height * spot.labelHeight),
                            strokeWidth = if (highlighted) 2.dp.toPx() else 1.dp.toPx(),
                        )
                        drawCircle(marker, radius, center)
                        drawCircle(markerOutline, radius, center, style = Stroke(1.dp.toPx()))
                    }
                }
            }
            FigureLabelColumn(
                Modifier.weight(1f).fillMaxHeight(), rankingByGroup, hotspots.filter { it.labelSide == LabelSide.RIGHT },
            ) { selected = it }
        }

        entry?.let { SelectedMuscle(entry) }
        Text(stringResource(R.string.body_muscle_list), style = MaterialTheme.typography.titleLarge)
        ranking.forEach { muscle ->
            OutlinedButton(
                onClick = {
                    showSide(
                        if (muscle.muscleGroup == MuscleGroup.LEGS || frontHotspots.any { it.group == muscle.muscleGroup }) {
                            BodySide.FRONT
                        } else BodySide.BACK,
                    )
                    selected = muscle.muscleGroup
                },
                modifier = Modifier.fillMaxWidth().testTag("body-${muscle.muscleGroup.name}"),
            ) {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(stringResource(muscleName(muscle.muscleGroup)), style = MaterialTheme.typography.titleMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        RankIcon(muscle.rank)
                        Text(
                            "${weightLabel(muscle)} · ${stringResource(rankName(muscle.rank))}",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }
        }
    }
    if (showRanks) RankGuide(ranking, onClose = { showRanks = false })
}

@Composable
private fun FigureLabelColumn(
    modifier: Modifier,
    ranking: Map<MuscleGroup, MuscleRankingEntry>,
    hotspots: List<Hotspot>,
    onSelect: (MuscleGroup) -> Unit,
) {
    Box(modifier) {
        hotspots.forEach { spot ->
            ranking[spot.group]?.let { entry ->
                Box(Modifier.align(Alignment.TopCenter).offset(y = figureHeight * spot.labelHeight - 24.dp)) {
                    FigureMuscleLabel(entry) { onSelect(spot.group) }
                }
            }
        }
    }
}

@Composable
private fun FigureMuscleLabel(entry: MuscleRankingEntry, onClick: () -> Unit) {
    val name = stringResource(muscleName(entry.muscleGroup))
    val rank = stringResource(rankName(entry.rank))
    val weight = entry.maxWeightKg?.let {
        "${formatWeight(it, currentAppLocale())} kg"
    } ?: stringResource(R.string.body_figure_no_weight)
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("body-label-${entry.muscleGroup.name}")
            .semantics(mergeDescendants = true) { contentDescription = "$name, $weight, $rank" },
    ) {
        Column(
            Modifier.padding(horizontal = 6.dp, vertical = 5.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(name, style = MaterialTheme.typography.labelSmall, maxLines = 2)
            Row(horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(weight, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.labelSmall, maxLines = 1)
                RankIcon(entry.rank, Modifier.size(14.dp).testTag("body-rank-${entry.muscleGroup.name}"))
            }
        }
    }
}

@Composable
private fun SelectedMuscle(entry: MuscleRankingEntry) {
    val nextRank = entry.rank.nextMinimum
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            RankIcon(entry.rank)
            Text(
                "${stringResource(muscleName(entry.muscleGroup))} · ${stringResource(rankName(entry.rank))}",
                style = MaterialTheme.typography.titleLarge,
            )
        }
        Text(stringResource(R.string.body_points, entry.points))
        Text(weightLabel(entry))
        Text(pluralStringResource(R.plurals.body_series, entry.series, entry.series))
        Text(stringResource(R.string.body_total_repetitions, entry.repetitions))
        Text(
            if (nextRank == null) stringResource(R.string.body_max_rank)
            else stringResource(R.string.points_to_next_rank, nextRank - entry.points, stringResource(rankName(MuscleRank.entries.first { it.minimumPoints == nextRank }))),
        )
    }
}

@Composable
private fun RankGuide(ranking: List<MuscleRankingEntry>, onClose: () -> Unit) {
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.rank_guide)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.rank_how_points_work))
                Text(stringResource(R.string.rank_example))
                MuscleRank.entries.forEach { rank ->
                    val interval = when (val upper = rank.nextMinimum) {
                        null -> stringResource(R.string.rank_open_interval, rank.minimumPoints)
                        1 -> stringResource(R.string.body_points, 0)
                        else -> stringResource(R.string.rank_interval, rank.minimumPoints, upper - 1)
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RankIcon(rank)
                        Text(stringResource(rankName(rank)), Modifier.weight(1f))
                        Text(interval)
                    }
                }
                Text(stringResource(R.string.body_muscle_list), style = MaterialTheme.typography.titleMedium)
                ranking.forEach { entry ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        RankIcon(entry.rank)
                        Column {
                            Text(stringResource(muscleName(entry.muscleGroup)), style = MaterialTheme.typography.titleSmall)
                            Text(stringResource(R.string.rank_progress, stringResource(rankName(entry.rank)), entry.points))
                            entry.pointsToNextRank?.let { remaining ->
                                val next = MuscleRank.entries.first { it.minimumPoints == entry.rank.nextMinimum }
                                Text(stringResource(R.string.points_to_next_rank, remaining, stringResource(rankName(next))))
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.close)) } },
    )
}

@Composable
private fun RankIcon(rank: MuscleRank, modifier: Modifier = Modifier.size(20.dp)) {
    val image = when (rank) {
        MuscleRank.NONE -> R.drawable.ic_rank_empty
        MuscleRank.PLATINUM -> R.drawable.ic_platinum
        MuscleRank.DIAMOND -> R.drawable.ic_diamond
        else -> R.drawable.ic_medal
    }
    val color = when (rank) {
        MuscleRank.BRONZE -> Color(0xFFAD643A)
        MuscleRank.SILVER -> MaterialTheme.colorScheme.onSurfaceVariant
        MuscleRank.GOLD -> Color(0xFFB8840C)
        MuscleRank.PLATINUM -> MaterialTheme.colorScheme.tertiary
        MuscleRank.DIAMOND -> MaterialTheme.colorScheme.primary
        MuscleRank.NONE -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Icon(painterResource(image), contentDescription = null, modifier = modifier, tint = color)
}

@Composable
private fun weightLabel(entry: MuscleRankingEntry): String = entry.maxWeightKg?.let {
    stringResource(R.string.body_max_weight, formatWeight(it, currentAppLocale()))
} ?: stringResource(R.string.body_no_weight)

private fun rankName(rank: MuscleRank): Int = when (rank) {
    MuscleRank.NONE -> R.string.rank_no_record
    MuscleRank.BRONZE -> R.string.rank_bronze
    MuscleRank.SILVER -> R.string.rank_silver
    MuscleRank.GOLD -> R.string.rank_gold
    MuscleRank.PLATINUM -> R.string.rank_platinum
    MuscleRank.DIAMOND -> R.string.rank_diamond
}
