package com.compileerezacheng.trainus.ui.body

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.compileerezacheng.trainus.R
import com.compileerezacheng.trainus.data.LocalWorkoutRepository
import com.compileerezacheng.trainus.domain.CompletedWorkout
import com.compileerezacheng.trainus.domain.MuscleGroup
import com.compileerezacheng.trainus.domain.MuscleRank
import com.compileerezacheng.trainus.domain.MuscleRankingEntry
import com.compileerezacheng.trainus.domain.SharedBodyProfile
import com.compileerezacheng.trainus.domain.User
import com.compileerezacheng.trainus.domain.calculateMuscleRanking
import com.compileerezacheng.trainus.ui.currentAppLocale
import com.compileerezacheng.trainus.ui.formatWeight
import com.compileerezacheng.trainus.ui.isDisplayed
import com.compileerezacheng.trainus.ui.muscleName
import kotlinx.coroutines.CancellationException

internal enum class BodySide(val label: Int, val defaultMuscle: MuscleGroup) {
    FRONT(R.string.body_front, MuscleGroup.CHEST),
    BACK(R.string.body_back, MuscleGroup.LATS),
}

private const val imageAspectRatio = bodyArtWidth / bodyArtHeight

@Composable
internal fun BodyScreen(user: User, repository: LocalWorkoutRepository, figure: BodyFigure) {
    val context = LocalContext.current
    val preferences = remember(context, user.id) { context.bodyPreferences(user.id) }
    var side by rememberSaveable(user.id) {
        mutableStateOf(runCatching { BodySide.valueOf(preferences.getString("side", "FRONT")!!) }.getOrDefault(BodySide.FRONT))
    }
    var selected by rememberSaveable(user.id) { mutableStateOf<MuscleGroup?>(null) }
    var showRanks by rememberSaveable(user.id) { mutableStateOf(false) }
    var workouts by remember(user.id) { mutableStateOf<List<CompletedWorkout>?>(null) }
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
        calculateMuscleRanking(user, workouts.orEmpty())
            .filter(MuscleRankingEntry::isDisplayed)
            .associateBy { it.muscleGroup }
    }
    val regions = remember(figure, side, ranking) {
        bodyMuscleRegions(figure, side).filter { it.group in ranking }
    }
    val ranks = remember(ranking) { ranking.mapValues { it.value.rank } }
    val selectedGroup = selected?.takeIf { group -> regions.any { it.group == group } } ?: side.defaultMuscle

    Column(
        Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(
            Modifier.widthIn(max = 620.dp).fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = { showRanks = true }, modifier = Modifier.testTag("rank-guide")) {
                Icon(painterResource(R.drawable.ic_ranks), contentDescription = stringResource(R.string.rank_guide))
            }
        }
        if (workouts != null) {
            Row(
                Modifier.widthIn(max = 620.dp).fillMaxWidth().weight(1f),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MuscleMap(
                    figure, side, regions, ranks,
                    Modifier.weight(1.2f).fillMaxHeight(),
                    selected = selectedGroup,
                    onSelect = { selected = it },
                )
                SelectedMuscle(ranking.getValue(selectedGroup), Modifier.weight(1f))
            }
        } else {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                if (loadError) {
                    Text(stringResource(R.string.body_load_failed), color = MaterialTheme.colorScheme.error)
                } else {
                    CircularProgressIndicator()
                }
            }
        }
        SingleChoiceSegmentedButtonRow(Modifier.widthIn(max = 240.dp).fillMaxWidth()) {
            BodySide.entries.forEachIndexed { index, option ->
                SegmentedButton(
                    selected = side == option,
                    onClick = {
                        if (side != option) {
                            side = option
                            selected = null
                            preferences.edit().putString("side", option.name).apply()
                        }
                    },
                    shape = SegmentedButtonDefaults.itemShape(index, BodySide.entries.size),
                    modifier = Modifier.testTag("body-side-${option.name}"),
                ) {
                    Text(stringResource(option.label))
                }
            }
        }
    }
    if (showRanks) RankGuide(onClose = { showRanks = false })
}

@Composable
internal fun RankedBodyMini(profile: SharedBodyProfile, side: BodySide, modifier: Modifier) {
    val figure = BodyFigure.entries.firstOrNull { it.name == profile.figure } ?: BodyFigure.MALE
    val regions = remember(figure, side, profile.ranks) {
        bodyMuscleRegions(figure, side).filter {
            it.group in profile.ranks || (it.group != MuscleGroup.BACK && it.group != MuscleGroup.LEGS)
        }
    }
    MuscleMap(figure, side, regions, profile.ranks, modifier)
}

@Composable
private fun MuscleMap(
    figure: BodyFigure,
    side: BodySide,
    regions: List<BodyMuscleRegion>,
    ranks: Map<MuscleGroup, MuscleRank>,
    modifier: Modifier,
    selected: MuscleGroup? = null,
    onSelect: ((MuscleGroup) -> Unit)? = null,
) {
    val select by rememberUpdatedState(onSelect)
    val description = "${stringResource(figure.label)}, ${stringResource(side.label)}"
    val selectionActions = if (onSelect == null) emptyList() else regions.map { region ->
        val name = stringResource(muscleName(region.group))
        val rank = stringResource(rankName(ranks[region.group] ?: MuscleRank.NONE))
        CustomAccessibilityAction("$name, $rank") {
            select?.invoke(region.group)
            true
        }
    }
    BoxWithConstraints(modifier, contentAlignment = if (onSelect == null) Alignment.Center else Alignment.CenterEnd) {
        val artWidth = minOf(maxWidth, maxHeight * imageAspectRatio)
        Box(Modifier.size(artWidth, artWidth / imageAspectRatio)) {
            Image(
                painter = painterResource(if (side == BodySide.FRONT) figure.frontImage else figure.backImage),
                contentDescription = null,
                contentScale = ContentScale.FillBounds,
                modifier = Modifier.matchParentSize(),
            )
            Canvas(
                Modifier.matchParentSize().testTag("body-art-${figure.name}-${side.name}")
                    .semantics {
                        contentDescription = description
                        customActions = selectionActions
                    }
                    .then(if (onSelect == null) Modifier else Modifier.pointerInput(regions) {
                        detectTapGestures { tap ->
                            val artPoint = Offset(tap.x * bodyArtWidth / size.width, tap.y * bodyArtHeight / size.height)
                            regions.lastOrNull { artPoint in it }?.let { select?.invoke(it.group) }
                        }
                    }),
            ) {
                scale(size.width / bodyArtWidth, size.height / bodyArtHeight, pivot = Offset.Zero) {
                    regions.forEach { region ->
                        val rank = ranks[region.group] ?: MuscleRank.NONE
                        if (rank != MuscleRank.NONE) {
                            drawPath(region.outline, rankColor(rank).copy(alpha = .74f))
                        }
                    }
                    regions.firstOrNull { it.group == selected }?.let { region ->
                        drawPath(region.outline, Color(0xFFF9FAFC), style = Stroke(width = 3.5f))
                    }
                }
            }
        }
    }
}

@Composable
private fun SelectedMuscle(entry: MuscleRankingEntry, modifier: Modifier) {
    val nextRank = entry.rank.nextMinimum
    val detailStyle = MaterialTheme.typography.bodySmall
    Column(
        modifier.testTag("body-muscle-details").semantics { liveRegion = LiveRegionMode.Polite },
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(stringResource(muscleName(entry.muscleGroup)), style = MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            RankIcon(entry.rank, Modifier.size(16.dp))
            Text(
                stringResource(rankName(entry.rank)),
                style = MaterialTheme.typography.labelLarge,
            )
        }
        if (entry.rank != MuscleRank.NONE) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(weightLabel(entry), style = detailStyle)
                Text(stringResource(R.string.body_points, entry.points), style = detailStyle)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(pluralStringResource(R.plurals.body_series, entry.series, entry.series), style = detailStyle)
                Text(stringResource(R.string.body_total_repetitions, entry.repetitions), style = detailStyle)
            }
            val progress = if (nextRank == null) {
                stringResource(R.string.body_max_rank)
            } else {
                val nextRankName = rankName(MuscleRank.entries.first { it.minimumPoints == nextRank })
                stringResource(R.string.points_to_next_rank, nextRank - entry.points, stringResource(nextRankName))
            }
            Text(progress, style = detailStyle, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun RankGuide(onClose: () -> Unit) {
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
    val color = if (rank == MuscleRank.NONE) MaterialTheme.colorScheme.onSurfaceVariant else rankColor(rank)
    Icon(painterResource(image), contentDescription = null, modifier = modifier, tint = color)
}

private fun rankColor(rank: MuscleRank): Color = when (rank) {
    MuscleRank.NONE -> Color.Transparent
    MuscleRank.BRONZE -> Color(0xFFF07829)
    MuscleRank.SILVER -> Color(0xFFBFD3E9)
    MuscleRank.GOLD -> Color(0xFFFFCE18)
    MuscleRank.PLATINUM -> Color(0xFF14E4BD)
    MuscleRank.DIAMOND -> Color(0xFF2DABFF)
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
