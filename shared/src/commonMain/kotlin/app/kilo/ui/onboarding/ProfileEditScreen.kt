package app.kilo.ui.onboarding

import app.kilo.i18n.tr
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.kilo.domain.ActivityLevel
import app.kilo.domain.DateText
import app.kilo.domain.EnergyPlan
import app.kilo.domain.GoalType
import app.kilo.domain.NumberText
import app.kilo.domain.Sex
import app.kilo.domain.WeightUnit
import app.kilo.ui.PlatformBackHandler
import app.kilo.ui.components.ChoiceTile
import app.kilo.ui.components.DetailScreen
import app.kilo.ui.components.GroupLabel
import app.kilo.ui.components.HeroCard
import app.kilo.ui.components.NumberFieldRow
import app.kilo.ui.components.PrimaryButton
import app.kilo.ui.components.SecondaryButton
import app.kilo.ui.components.SegmentedControl
import app.kilo.ui.components.ValueUnit
import app.kilo.ui.sources.ConfirmDialog
import app.kilo.ui.sources.DialogSurface
import app.kilo.ui.theme.KiloTheme
import app.kilo.ui.theme.KiloType
import org.koin.compose.viewmodel.koinViewModel

private val rates = listOf(0.25, 0.5, 0.75)

/**
 * Editing the profile and goal from 我的: every field on one page, the new daily budget worked
 * out live underneath, and one save. The first-run flow walks the same fields as four steps.
 */
@Composable
fun ProfileEditScreen(onDone: () -> Unit, onCancel: () -> Unit) {
    val vm: OnboardingViewModel = koinViewModel(key = "onboarding-edit")
    LaunchedEffect(Unit) { vm.start(editing = true) }
    val state by vm.state.collectAsState()
    var floorDialog by remember { mutableStateOf(false) }
    var confirmLeave by remember { mutableStateOf(false) }
    val leave = { if (state.dirty) confirmLeave = true else onCancel() }
    PlatformBackHandler(enabled = true, onBack = leave)

    val plan = state.plan
    DetailScreen(
        title = tr("资料与目标", "Profile & goal"),
        onBack = leave,
        bottomBar = {
            PrimaryButton(
                tr("保存", "Save"),
                { if (plan?.belowFloor == true) floorDialog = true else vm.save(null, onDone) },
                Modifier.fillMaxWidth(),
                enabled = plan != null && state.dirty && !state.saving,
            )
        },
    ) {
        GroupLabel(tr("基本信息", "About you"))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ChoiceTile(tr("男", "Male"), state.sex == Sex.MALE, { vm.setSex(Sex.MALE) }, Modifier.weight(1f))
            ChoiceTile(tr("女", "Female"), state.sex == Sex.FEMALE, { vm.setSex(Sex.FEMALE) }, Modifier.weight(1f))
        }
        NumberFieldRow(
            tr("出生年份", "Birth year"), state.birthYear, vm::setBirthYear, tr("年", ""),
            decimal = false, error = state.birthYear.length == 4 && state.birthYearValue == null,
        )
        NumberFieldRow(tr("身高", "Height"), state.heightCm, vm::setHeight, "cm", error = state.heightCm.length >= 3 && state.heightValue == null)
        NumberFieldRow(
            tr("当前体重", "Current weight"), state.weightKg, vm::setWeight, state.units.weightLabel,
            error = state.weightKg.length >= 2 && state.weightValue == null,
            imeAction = androidx.compose.ui.text.input.ImeAction.Done,
        )

        GroupLabel(tr("日常活动", "Daily activity"))
        ActivityLevel.entries.chunked(2).forEach { pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                pair.forEach { level ->
                    ChoiceTile(level.title(), state.activity == level, { vm.setActivity(level) }, Modifier.weight(1f), detail = level.steps())
                }
            }
        }

        GroupLabel(tr("目标", "Goal"))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GoalType.entries.forEach { goal ->
                ChoiceTile(goal.title(), state.goal == goal, { vm.setGoal(goal) }, Modifier.weight(1f))
            }
        }
        if (state.goal != null && state.goal != GoalType.MAINTAIN) {
            NumberFieldRow(
                tr("目标体重", "Goal weight"), state.targetWeightKg, vm::setTarget, state.units.weightLabel,
                error = state.targetWeightKg.length >= 2 && state.targetValue == null,
                imeAction = androidx.compose.ui.text.input.ImeAction.Done,
            )
            HealthyRangeHint(state)
            Text(tr("每周变化 · ${state.units.weightLabel}", "Weekly change · ${state.units.weightLabel}"), Modifier.padding(start = 4.dp, top = 4.dp), style = KiloType.label, color = KiloTheme.colors.inkMuted)
            SegmentedControl(
                options = rates.map { if (state.units.weight == WeightUnit.KG) it.toString() else NumberText.oneDecimalTrim(state.units.weight(it)) },
                selectedIndex = rates.indexOf(state.ratePerWeekKg).coerceAtLeast(0),
                onSelect = { vm.setRate(rates[it]) },
            )
        }

        if (plan != null) {
            GroupLabel(tr("每日目标", "Daily targets"))
            BudgetCard(state, plan, vm)
            MacroCard(plan)
        }
    }

    if (floorDialog && plan != null) {
        BudgetFloorDialog(state, plan, onDismiss = { floorDialog = false }) { budget ->
            floorDialog = false
            vm.save(budget, onDone)
        }
    }
    if (confirmLeave) {
        ConfirmDialog(tr("放弃修改？", "Discard changes?"), tr("放弃", "Discard"), danger = true, onDismiss = { confirmLeave = false }) {
            confirmLeave = false
            onCancel()
        }
    }
}

@Composable
private fun BudgetCard(state: OnboardingState, plan: EnergyPlan, vm: OnboardingViewModel) {
    val c = KiloTheme.colors
    val u = state.units
    HeroCard(spacing = 4.dp) {
        Text(tr("每日热量预算", "Daily calorie budget"), style = KiloType.label, color = c.onHeroMuted)
        Row(verticalAlignment = Alignment.Bottom) {
            ValueUnit(u.energyText(plan.budget), u.energyLabel, 44.sp, Modifier.weight(1f), color = c.lime, unitColor = c.onHeroMuted, unitSize = 14.sp)
            val before = state.originalBudget
            if (before != null && before != plan.budget) {
                Text(tr("原来 ${u.energyText(before)}", "Was ${u.energyText(before)}"), Modifier.padding(bottom = 8.dp), style = KiloType.caption, color = c.onHeroMuted)
            }
        }
        Spacer(Modifier.height(8.dp))
        ResultRow(tr("基础代谢", "BMR"), null, u.energyText(plan.bmr))
        ResultRow(tr("日常消耗", "Daily burn"), state.activity?.title(), u.energyText(plan.expenditure))
        when (state.goal) {
            GoalType.LOSE -> ResultRow(tr("目标缺口", "Target deficit"), tr("每周 −${u.weightText(state.ratePerWeekKg)} ${u.weightLabel}", "−${u.weightText(state.ratePerWeekKg)} ${u.weightLabel} a week"), u.energyText(plan.adjustment))
            GoalType.GAIN -> ResultRow(tr("目标盈余", "Target surplus"), tr("每周 +${u.weightText(state.ratePerWeekKg)} ${u.weightLabel}", "+${u.weightText(state.ratePerWeekKg)} ${u.weightLabel} a week"), "+" + u.energyText(plan.adjustment))
            else -> Unit
        }
        if (state.goal != GoalType.MAINTAIN) {
            vm.goalDate(state)?.let { ResultRow(tr("预计达成", "Expected"), null, DateText.yearMonth(it)) }
        }
    }
}

/** The plan's budget is under the safe floor: use the floor, or keep the plan's number anyway. */
@Composable
internal fun BudgetFloorDialog(state: OnboardingState, plan: EnergyPlan, onDismiss: () -> Unit, onSave: (budget: Int?) -> Unit) {
    val u = state.units
    DialogSurface(tr("低于建议下限", "Below the recommended minimum"), onDismiss) {
        Text(
            tr("每日预算 ${u.energyWithUnit(plan.budget)}，低于建议下限 ${u.energyWithUnit(plan.floor)}。", "A daily budget of ${u.energyWithUnit(plan.budget)} is below the recommended minimum of ${u.energyWithUnit(plan.floor)}."),
            style = KiloType.body,
            color = KiloTheme.colors.inkMuted,
        )
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            PrimaryButton(tr("使用 ${u.energyWithUnit(plan.floor)}", "Use ${u.energyWithUnit(plan.floor)}"), { onSave(plan.floor) }, Modifier.fillMaxWidth().height(52.dp))
            SecondaryButton(tr("仍用 ${u.energyWithUnit(plan.budget)}", "Keep ${u.energyWithUnit(plan.budget)}"), { onSave(null) }, Modifier.fillMaxWidth().height(52.dp))
        }
    }
}
