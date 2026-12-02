package app.kilo.ui.onboarding

import app.kilo.i18n.tr
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.kilo.domain.ActivityLevel
import app.kilo.domain.DateText
import app.kilo.domain.EnergyPlan
import app.kilo.domain.GoalType
import app.kilo.domain.NumberText
import app.kilo.domain.Sex
import app.kilo.ui.PlatformBackHandler
import app.kilo.ui.components.ChoiceTile
import app.kilo.ui.components.CircleIconButton
import app.kilo.ui.components.Divider
import app.kilo.ui.components.Dot
import app.kilo.ui.components.HeroCard
import app.kilo.ui.components.KiloCard
import app.kilo.ui.components.NumText
import app.kilo.ui.components.NumberFieldRow
import app.kilo.ui.components.PrimaryButton
import app.kilo.ui.components.SecondaryButton
import app.kilo.ui.components.SegmentedControl
import app.kilo.ui.components.ValueUnit
import app.kilo.ui.theme.KiloIcons
import app.kilo.ui.theme.KiloTheme
import app.kilo.ui.theme.KiloType
import org.koin.compose.viewmodel.koinViewModel

private val rates = listOf(0.25, 0.5, 0.75)

fun ActivityLevel.title(): String = when (this) {
    ActivityLevel.SEDENTARY -> tr("久坐", "Sedentary")
    ActivityLevel.LIGHT -> tr("轻度活动", "Lightly active")
    ActivityLevel.MODERATE -> tr("中度活动", "Moderately active")
    ActivityLevel.HIGH -> tr("高度活动", "Very active")
}

internal fun ActivityLevel.steps(): String = when (this) {
    ActivityLevel.SEDENTARY -> tr("< 5,000 步 / 天", "< 5,000 steps / day")
    ActivityLevel.LIGHT -> tr("5,000–8,000 步 / 天", "5,000–8,000 steps / day")
    ActivityLevel.MODERATE -> tr("8,000–12,000 步 / 天", "8,000–12,000 steps / day")
    ActivityLevel.HIGH -> tr("> 12,000 步 / 天", "> 12,000 steps / day")
}

fun GoalType.title(): String = when (this) {
    GoalType.LOSE -> tr("减脂", "Lose fat")
    GoalType.MAINTAIN -> tr("维持", "Maintain")
    GoalType.GAIN -> tr("增肌", "Build muscle")
}

@Composable
fun OnboardingScreen(editing: Boolean, onDone: () -> Unit, onCancel: (() -> Unit)?) {
    val vm: OnboardingViewModel = koinViewModel(key = if (editing) "onboarding-edit" else "onboarding")
    LaunchedEffect(editing) { vm.start(editing) }
    val state by vm.state.collectAsState()
    var floorDialog by remember { mutableStateOf(false) }

    PlatformBackHandler(enabled = state.step > 0 || onCancel != null) {
        if (state.step > 0) vm.back() else onCancel?.invoke()
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(KiloTheme.colors.background)
            .windowInsetsPadding(WindowInsets.statusBars)
            .imePadding(),
    ) {
        StepHeader(
            step = state.step,
            onBack = when {
                state.step > 0 -> vm::back
                onCancel != null -> onCancel
                else -> null
            },
        )
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            when (state.step) {
                0 -> BasicsStep(state, vm)
                1 -> ActivityStep(state, vm)
                2 -> GoalStep(state, vm)
                else -> state.plan?.let { ResultStep(state, it, vm) }
            }
        }
        Row(
            Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.navigationBars)
                .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (state.step < OnboardingViewModel.LAST_STEP) {
                PrimaryButton(tr("继续", "Continue"), vm::next, Modifier.fillMaxWidth(), enabled = state.canContinue)
            } else {
                SecondaryButton(tr("调整", "Adjust"), { vm.goTo(2) }, Modifier.weight(1f))
                PrimaryButton(
                    text = if (state.editing) tr("保存", "Save") else tr("开始使用", "Get started"),
                    onClick = {
                        if (state.plan?.belowFloor == true) floorDialog = true else vm.save(null, onDone)
                    },
                    modifier = Modifier.weight(2f),
                    enabled = !state.saving && state.plan != null,
                )
            }
        }
    }

    val plan = state.plan
    if (floorDialog && plan != null) {
        BudgetFloorDialog(state, plan, onDismiss = { floorDialog = false }) { budget ->
            floorDialog = false
            vm.save(budget, onDone)
        }
    }
}

@Composable
private fun StepHeader(step: Int, onBack: (() -> Unit)?) {
    Row(
        Modifier.fillMaxWidth().height(64.dp).padding(start = 12.dp, end = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (onBack != null) {
            CircleIconButton(KiloIcons.ChevronLeft, tr("返回", "Back"), onBack, container = KiloTheme.colors.background, iconSize = 22.dp)
        } else {
            Spacer(Modifier.width(8.dp))
        }
        Row(
            Modifier.weight(1f).semantics { contentDescription = tr("第 ${step + 1} 步，共 4 步", "Step ${step + 1} of 4") },
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            repeat(4) { index ->
                Box(
                    Modifier
                        .weight(1f)
                        .height(4.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(if (index <= step) KiloTheme.colors.ink else KiloTheme.colors.border),
                )
            }
        }
        NumText("${step + 1} / 4", 13.sp, color = KiloTheme.colors.inkMuted, weight = FontWeight.Medium)
    }
}

@Composable
private fun StepTitle(text: String) {
    Text(text, Modifier.padding(start = 4.dp, top = 4.dp, bottom = 4.dp), style = KiloType.display)
}

@Composable
private fun BasicsStep(state: OnboardingState, vm: OnboardingViewModel) {
    StepTitle(tr("基本信息", "About you"))
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        ChoiceTile(tr("男", "Male"), state.sex == Sex.MALE, { vm.setSex(Sex.MALE) }, Modifier.weight(1f))
        ChoiceTile(tr("女", "Female"), state.sex == Sex.FEMALE, { vm.setSex(Sex.FEMALE) }, Modifier.weight(1f))
    }
    NumberFieldRow(
        tr("出生年份", "Birth year"), state.birthYear, vm::setBirthYear, tr("年", ""),
        decimal = false, placeholder = "1998",
        error = state.birthYear.length == 4 && state.birthYearValue == null,
    )
    NumberFieldRow(tr("身高", "Height"), state.heightCm, vm::setHeight, "cm", placeholder = "175", error = state.heightCm.length >= 3 && state.heightValue == null)
    NumberFieldRow(tr("体重", "Weight"), state.weightKg, vm::setWeight, state.units.weightLabel, placeholder = state.units.weightText(70.0), error = state.weightKg.length >= 2 && state.weightValue == null)
}

@Composable
private fun ActivityStep(state: OnboardingState, vm: OnboardingViewModel) {
    StepTitle(tr("日常活动", "Daily activity"))
    ActivityLevel.entries.forEach { level ->
        ChoiceTile(level.title(), state.activity == level, { vm.setActivity(level) }, Modifier.fillMaxWidth(), detail = level.steps())
    }
}

@Composable
private fun GoalStep(state: OnboardingState, vm: OnboardingViewModel) {
    StepTitle(tr("你的目标", "Your goal"))
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        GoalType.entries.forEach { goal ->
            ChoiceTile(goal.title(), state.goal == goal, { vm.setGoal(goal) }, Modifier.weight(1f))
        }
    }
    if (state.goal != null && state.goal != GoalType.MAINTAIN) {
        NumberFieldRow(
            tr("目标体重", "Goal weight"), state.targetWeightKg, vm::setTarget, state.units.weightLabel,
            placeholder = state.weightValue?.let { state.units.weightText(if (state.goal == GoalType.LOSE) it - 4 else it + 3) } ?: "",
            error = state.targetWeightKg.length >= 2 && state.targetValue == null,
        )
        HealthyRangeHint(state)
        Text(tr("每周变化 · ${state.units.weightLabel}", "Weekly change · ${state.units.weightLabel}"), Modifier.padding(start = 4.dp, top = 6.dp), style = KiloType.label, color = KiloTheme.colors.inkMuted)
        SegmentedControl(
            options = rates.map { if (state.units.weight == app.kilo.domain.WeightUnit.KG) it.toString() else NumberText.oneDecimalTrim(state.units.weight(it)) },
            selectedIndex = rates.indexOf(state.ratePerWeekKg).coerceAtLeast(0),
            onSelect = { vm.setRate(rates[it]) },
        )
    }
}

/** The healthy weight range for the entered height, under the target field. */
@Composable
internal fun HealthyRangeHint(state: OnboardingState) {
    val height = state.heightValue ?: return
    val range = app.kilo.domain.Energy.healthyRange(height)
    val u = state.units
    Text(
        tr("健康体重 ${u.weightText(range.start)}–${u.weightText(range.endInclusive)} ${u.weightLabel}", "Healthy weight ${u.weightText(range.start)}–${u.weightText(range.endInclusive)} ${u.weightLabel}"),
        Modifier.padding(start = 4.dp),
        style = KiloType.caption,
        color = KiloTheme.colors.inkMuted,
    )
}

@Composable
private fun ResultStep(state: OnboardingState, plan: EnergyPlan, vm: OnboardingViewModel) {
    val c = KiloTheme.colors
    StepTitle(tr("你的每日目标", "Your daily targets"))
    HeroCard(spacing = 4.dp) {
        Text(tr("每日热量预算", "Daily calorie budget"), style = KiloType.label, color = c.onHeroMuted)
        val u = state.units
        ValueUnit(u.energyText(plan.budget), u.energyLabel, 60.sp, color = c.lime, unitColor = c.onHeroMuted, unitSize = 15.sp)
        Spacer(Modifier.height(10.dp))
        ResultRow(tr("基础代谢", "BMR"), null, u.energyText(plan.bmr))
        ResultRow(tr("日常消耗", "Daily burn"), state.activity?.title(), u.energyText(plan.expenditure))
        when (state.goal) {
            GoalType.LOSE -> ResultRow(tr("目标缺口", "Target deficit"), tr("每周 −${u.weightText(state.ratePerWeekKg)} ${u.weightLabel}", "−${u.weightText(state.ratePerWeekKg)} ${u.weightLabel} a week"), u.energyText(plan.adjustment))
            GoalType.GAIN -> ResultRow(tr("目标盈余", "Target surplus"), tr("每周 +${u.weightText(state.ratePerWeekKg)} ${u.weightLabel}", "+${u.weightText(state.ratePerWeekKg)} ${u.weightLabel} a week"), "+" + u.energyText(plan.adjustment))
            else -> Unit
        }
    }
    MacroCard(plan)
    if (state.goal != GoalType.MAINTAIN) {
        val date = vm.goalDate(state)
        KiloCard(spacing = 14.dp) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(tr("目标体重", "Goal weight"), style = KiloType.caption, color = c.inkMuted)
                    ValueUnit(state.targetValue?.let(state.units::weightText) ?: "—", state.units.weightLabel, 24.sp)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(tr("预计达成", "Expected"), style = KiloType.caption, color = c.inkMuted)
                    Text(date?.let(DateText::yearMonth) ?: "—", fontSize = 20.sp, fontWeight = FontWeight.Bold)
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                NumText(state.weightValue?.let(state.units::weightText) ?: "", 13.sp)
                Box(Modifier.weight(1f).height(12.dp), contentAlignment = Alignment.Center) {
                    Box(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(c.line))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Box(Modifier.size(12.dp).clip(CircleShape).background(c.ink))
                        Box(Modifier.size(12.dp).clip(CircleShape).background(c.ink).padding(2.dp).clip(CircleShape).background(c.lime))
                    }
                }
                NumText(state.targetValue?.let(state.units::weightText) ?: "", 13.sp)
            }
        }
    }
}

@Composable
internal fun ResultRow(label: String, detail: String?, value: String) {
    val c = KiloTheme.colors
    Divider(c.heroTrack)
    Row(Modifier.fillMaxWidth().padding(vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, fontSize = 14.sp, color = Color(0xFFD3D5D0))
        if (detail != null) Text(" · $detail", fontSize = 12.sp, color = c.onHeroMuted)
        Spacer(Modifier.weight(1f))
        NumText(value, 16.sp, color = c.onHero)
    }
}

@Composable
internal fun MacroCard(plan: EnergyPlan) {
    val c = KiloTheme.colors
    val m = plan.macros
    val kcalP = m.proteinG * 4f
    val kcalC = m.carbsG * 4f
    val kcalF = m.fatG * 9f
    val total = (kcalP + kcalC + kcalF).coerceAtLeast(1f)
    KiloCard(spacing = 14.dp) {
        Text(tr("宏量营养素", "Macros"), style = KiloType.cardTitle)
        Row(Modifier.fillMaxWidth().height(12.dp).clip(RoundedCornerShape(6.dp)), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            Box(Modifier.weight(kcalP.coerceAtLeast(1f)).height(12.dp).background(c.protein))
            Box(Modifier.weight(kcalC.coerceAtLeast(1f)).height(12.dp).background(c.carbs))
            Box(Modifier.weight(kcalF.coerceAtLeast(1f)).height(12.dp).background(c.fat))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            MacroLegend(tr("蛋白质", "Protein"), m.proteinG, kcalP / total, c.protein, Modifier.weight(1f))
            MacroLegend(tr("碳水", "Carbs"), m.carbsG, kcalC / total, c.carbs, Modifier.weight(1f))
            MacroLegend(tr("脂肪", "Fat"), m.fatG, kcalF / total, c.fat, Modifier.weight(1f))
        }
    }
}

@Composable
private fun MacroLegend(label: String, grams: Int, share: Float, color: Color, modifier: Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Dot(color)
            Text(label, style = KiloType.caption, color = KiloTheme.colors.inkMuted)
        }
        ValueUnit("$grams", "g", 20.sp)
        NumText("${(share * 100).toInt()}%", 12.sp, color = KiloTheme.colors.inkMuted, weight = FontWeight.Medium)
    }
}
