package app.kilo.ui.food

import app.kilo.i18n.tr
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.kilo.ai.FoodAi
import app.kilo.ai.FoodAiResult
import app.kilo.data.DiaryRepository
import app.kilo.data.EntrySource
import app.kilo.data.Food
import app.kilo.data.FoodRepository
import app.kilo.data.FoodSuggestion
import app.kilo.data.Meal
import app.kilo.data.NewFoodEntry
import app.kilo.data.PhotoStore
import app.kilo.data.SettingsRepository
import app.kilo.data.toMeal
import app.kilo.domain.DraftItem
import app.kilo.domain.DraftOrigin
import app.kilo.domain.FoodMath
import app.kilo.domain.Nutrition
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** How the add screen opens: straight into the camera, the gallery, the text box, quick calories or search. */
enum class AddStart { NONE, CAMERA, GALLERY, TEXT, QUICK, SEARCH }

sealed interface AiPhase {
    data object Idle : AiPhase
    data class Working(val photo: Boolean) : AiPhase
    data class Failed(val message: String, val needsSetup: Boolean) : AiPhase
}

data class FoodFlowState(
    val meal: Meal = Meal.LUNCH,
    val epochDay: Int = 0,
    val describing: Boolean = false,
    val description: String = "",
    val ai: AiPhase = AiPhase.Idle,
    val drafts: List<DraftItem> = emptyList(),
    val photo: ByteArray? = null,
    val source: EntrySource = EntrySource.TEXT,
    val saving: Boolean = false,
    /** Last thing added from search or suggestions, shown briefly. */
    val notice: String? = null,
    /** Rows the notice just added, so 撤销 can remove them. */
    val noticeIds: List<Long> = emptyList(),
) {
    val total: Nutrition get() = FoodMath.total(drafts)
}

@OptIn(ExperimentalCoroutinesApi::class)
class FoodFlowViewModel(
    private val foods: FoodRepository,
    private val diary: DiaryRepository,
    private val ai: FoodAi,
    private val photos: PhotoStore,
    private val settings: SettingsRepository,
) : ViewModel() {
    private val _state = MutableStateFlow(FoodFlowState())
    val state: StateFlow<FoodFlowState> = _state

    private val query = MutableStateFlow("")
    val queryText: StateFlow<String> = query
    val results: StateFlow<List<Food>> = query.flatMapLatest { foods.search(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val recent: StateFlow<List<FoodSuggestion>> = foods.recent.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val frequent: StateFlow<List<FoodSuggestion>> = foods.frequent.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val custom: StateFlow<List<Food>> = foods.custom.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** The category open in the 食物库 tab. */
    val libraryCategory = MutableStateFlow(app.kilo.data.FoodCategory.entries.first())
    val library: StateFlow<List<Food>> = libraryCategory.flatMapLatest { foods.category(it.key) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private var aiJob: Job? = null
    private var nextKey = 1000

    init {
        viewModelScope.launch { foods.ensureSeeded() }
    }

    private var activeToken: Long? = null

    /** Resets the flow for a newly opened add screen; false when [token] is the screen already open. */
    fun begin(token: Long, meal: Meal, epochDay: Int): Boolean {
        if (token == activeToken) return false
        activeToken = token
        aiJob?.cancel()
        query.value = ""
        _state.value = FoodFlowState(meal = meal, epochDay = epochDay)
        return true
    }

    fun setMeal(meal: Meal) = _state.update { it.copy(meal = meal) }
    fun setQuery(value: String) {
        query.value = value
    }
    fun setDescribing(on: Boolean) = _state.update { it.copy(describing = on) }
    fun setDescription(value: String) = _state.update { it.copy(description = value) }
    fun clearNotice(text: String) = _state.update { if (it.notice == text) it.copy(notice = null, noticeIds = emptyList()) else it }

    fun undoAdd() {
        val ids = _state.value.noticeIds
        if (ids.isEmpty()) return
        _state.update { it.copy(notice = null, noticeIds = emptyList()) }
        viewModelScope.launch { ids.forEach { diary.deleteEntry(it) } }
    }
    fun dismissError() = _state.update { it.copy(ai = AiPhase.Idle) }

    fun recognizeText(onReady: () -> Unit) {
        val text = _state.value.description.trim()
        if (text.isEmpty()) return
        runAi(photo = null, onReady) { ai.fromText(text) }
    }

    fun recognizePhoto(jpeg: ByteArray, onReady: () -> Unit) {
        runAi(photo = jpeg, onReady) { ai.fromPhoto(jpeg, _state.value.description.takeIf { _state.value.describing }) }
    }

    /** Sends what the user says is wrong back with the photo or description; the answer replaces the list. */
    fun revise(correction: String) {
        val s = _state.value
        if (correction.isBlank() || s.ai is AiPhase.Working) return
        val photo = s.photo
        runAi(photo = photo, onReady = {}) { ai.revise(photo, s.description.takeIf { it.isNotBlank() }, s.drafts, correction) }
    }

    /** A draft corrected by hand: its nutrition is what was typed, for the weight typed. */
    fun replaceDraft(key: Int, name: String, grams: Double, nutrition: Nutrition) = editDraft(key) { it.corrected(name, grams, nutrition) }

    fun cancelAi() {
        aiJob?.cancel()
        _state.update { it.copy(ai = AiPhase.Idle) }
    }

    private fun runAi(photo: ByteArray?, onReady: () -> Unit, call: suspend () -> FoodAiResult) {
        aiJob?.cancel()
        _state.update { it.copy(ai = AiPhase.Working(photo != null), photo = photo) }
        aiJob = viewModelScope.launch {
            when (val result = call()) {
                is FoodAiResult.Success -> {
                    _state.update {
                        it.copy(
                            ai = AiPhase.Idle,
                            drafts = result.items,
                            source = if (photo != null) EntrySource.PHOTO else EntrySource.TEXT,
                            meal = result.meal?.toMeal() ?: it.meal,
                        )
                    }
                    onReady()
                }
                is FoodAiResult.Failure -> _state.update { it.copy(ai = AiPhase.Failed(result.message, result.needsSetup)) }
            }
        }
    }

    // ---- confirm page ----

    fun stepDraft(key: Int, up: Boolean) = editDraft(key) { it.step(up) }
    fun setDraftGrams(key: Int, grams: Double) = editDraft(key) { it.withGrams(grams) }
    fun removeDraft(key: Int) = _state.update { s -> s.copy(drafts = s.drafts.filterNot { it.key == key }) }

    fun addManualDraft(name: String, grams: Double?, nutrition: Nutrition) = _state.update { s ->
        val g = grams?.takeIf { it > 0 } ?: 0.0
        s.copy(
            drafts = s.drafts + DraftItem(
                key = nextKey++,
                name = name,
                amountLabel = null,
                grams = g,
                baseGrams = g,
                base = nutrition,
                confidence = null,
                origin = DraftOrigin.ESTIMATE,
            ),
        )
    }

    private fun editDraft(key: Int, change: (DraftItem) -> DraftItem) = _state.update { s ->
        s.copy(drafts = s.drafts.map { if (it.key == key) change(it) else it })
    }

    fun confirm(onDone: () -> Unit) {
        val s = _state.value
        if (s.saving || s.drafts.isEmpty()) return
        _state.update { it.copy(saving = true) }
        viewModelScope.launch {
            val photoPath = s.photo?.takeIf { settings.savePhotos.first() }?.let { photos.save(it) }
            diary.addEntries(
                epochDay = s.epochDay,
                meal = s.meal,
                items = s.drafts.map { d ->
                    NewFoodEntry(
                        name = d.name,
                        grams = d.grams.takeIf { it > 0 },
                        amountLabel = d.amountLabel,
                        nutrition = d.nutrition,
                        confidence = d.confidence,
                        foodId = d.foodId,
                    )
                },
                source = s.source,
                photoPath = photoPath,
            )
            _state.update { it.copy(saving = false, drafts = emptyList(), photo = null, description = "", describing = false) }
            onDone()
        }
    }

    // ---- direct adds from search / suggestions / quick ----

    fun addFood(food: Food, grams: Double, amountLabel: String?) {
        val n = FoodMath.forGrams(food.per100, grams)
        log(NewFoodEntry(food.name, grams, amountLabel, n, null, food.id), EntrySource.SEARCH)
    }

    /** Logs a recent or frequent food again, at [grams] when the user changed the weight. */
    fun addSuggestion(s: FoodSuggestion, grams: Double? = null) {
        val old = s.grams
        val entry = if (grams != null && old != null && old > 0 && kotlin.math.abs(grams - old) >= 0.5) {
            NewFoodEntry(s.name, grams, null, s.nutrition.scaled(grams / old), null, s.foodId)
        } else {
            NewFoodEntry(s.name, s.grams, s.amountLabel, s.nutrition, null, s.foodId)
        }
        log(entry, EntrySource.SEARCH)
    }

    fun addQuick(name: String, nutrition: Nutrition) {
        log(NewFoodEntry(name.ifBlank { tr("快速记录", "Quick entry") }, null, null, nutrition, null, null), EntrySource.QUICK)
    }

    fun createCustomFood(name: String, per100: Nutrition, unitLabel: String?, unitGrams: Double?, onCreated: (Food) -> Unit) {
        viewModelScope.launch { onCreated(foods.addCustom(name, per100, unitLabel, unitGrams, liquid = false)) }
    }

    private fun log(entry: NewFoodEntry, source: EntrySource) {
        val s = _state.value
        viewModelScope.launch {
            val ids = diary.addEntries(s.epochDay, s.meal, listOf(entry), source, null)
            val units = settings.units.first()
            _state.update { it.copy(notice = tr("已添加 ${entry.name} · ${units.energyWithUnit(entry.nutrition.kcal)}", "Added ${entry.name} · ${units.energyWithUnit(entry.nutrition.kcal)}"), noticeIds = ids) }
        }
    }
}
