package app.kilo.data

import app.kilo.ai.AiConfig
import app.kilo.ai.AiProvider
import app.kilo.ai.ConfirmPolicy
import app.kilo.data.db.SettingDao
import app.kilo.data.db.SettingEntity
import app.kilo.domain.EnergyUnit
import app.kilo.domain.Units
import app.kilo.domain.WeightUnit
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map

class SettingsRepository(
    private val dao: SettingDao,
    private val secrets: SecretStore,
) {
    val aiConfig: Flow<AiConfig> = combine(
        dao.observe(KEY_AI_PROVIDER),
        dao.observe(KEY_AI_BASE_URL),
        dao.observe(KEY_AI_MODEL),
        dao.observe(KEY_AI_CONFIRM),
    ) { provider, baseUrl, model, confirm ->
        AiConfig(
            provider = AiProvider.entries.firstOrNull { it.name == provider } ?: AiProvider.OPENAI_COMPATIBLE,
            baseUrl = baseUrl.orEmpty(),
            model = model.orEmpty(),
            confirmPolicy = ConfirmPolicy.entries.firstOrNull { it.name == confirm } ?: ConfirmPolicy.ALWAYS,
        )
    }

    val waterGoalMl: Flow<Int> = dao.observe(KEY_WATER_GOAL).map { it?.toIntOrNull() ?: DEFAULT_WATER_GOAL_ML }

    /** Keep meal photos on the device after recognition (PRD FD-15); on by default. */
    val savePhotos: Flow<Boolean> = dao.observe(KEY_SAVE_PHOTOS).map { it != "false" }

    suspend fun setSavePhotos(enabled: Boolean) = dao.put(SettingEntity(KEY_SAVE_PHOTOS, enabled.toString()))

    /** Display units (PRD ST-04); kg and kcal unless changed. */
    val units: Flow<Units> = combine(dao.observe(KEY_WEIGHT_UNIT), dao.observe(KEY_ENERGY_UNIT)) { w, e ->
        Units(
            weight = WeightUnit.entries.firstOrNull { it.name == w } ?: WeightUnit.KG,
            energy = EnergyUnit.entries.firstOrNull { it.name == e } ?: EnergyUnit.KCAL,
        )
    }

    suspend fun setWeightUnit(unit: WeightUnit) = dao.put(SettingEntity(KEY_WEIGHT_UNIT, unit.name))

    suspend fun setEnergyUnit(unit: EnergyUnit) = dao.put(SettingEntity(KEY_ENERGY_UNIT, unit.name))

    /** AI 每日一句 on the Today page (PRD TD-09); on by default, needs a model. */
    val dailyTip: Flow<Boolean> = dao.observe(KEY_DAILY_TIP).map { it != "false" }

    suspend fun setDailyTip(enabled: Boolean) = dao.put(SettingEntity(KEY_DAILY_TIP, enabled.toString()))

    suspend fun saveAiConfig(config: AiConfig) {
        dao.put(SettingEntity(KEY_AI_PROVIDER, config.provider.name))
        dao.put(SettingEntity(KEY_AI_BASE_URL, config.baseUrl.trim()))
        dao.put(SettingEntity(KEY_AI_MODEL, config.model.trim()))
        dao.put(SettingEntity(KEY_AI_CONFIRM, config.confirmPolicy.name))
    }

    /**
     * The key for the provider in use. Each provider preset keeps its own key; the single key of
     * builds before 0.2.0-beta.2 moves to whichever provider is set up when it's first read.
     */
    suspend fun apiKey(): String? = apiKey(app.kilo.ai.AiPresets.match(aiConfig.first()).id, adoptLegacy = true)

    suspend fun apiKey(slot: String, adoptLegacy: Boolean = false): String? {
        secrets.get(slotKey(slot))?.let { return it }
        if (!adoptLegacy) return null
        val legacy = secrets.get(SECRET_API_KEY) ?: return null
        secrets.put(slotKey(slot), legacy)
        secrets.remove(SECRET_API_KEY)
        return legacy
    }

    suspend fun saveApiKey(key: String, slot: String) {
        if (key.isBlank()) secrets.remove(slotKey(slot)) else secrets.put(slotKey(slot), key.trim())
    }

    companion object {
        const val SECRET_API_KEY = "ai_api_key"
        fun slotKey(slot: String) = "$SECRET_API_KEY.$slot"
        const val DEFAULT_WATER_GOAL_ML = 2000
        private const val KEY_AI_PROVIDER = "ai.provider"
        private const val KEY_AI_BASE_URL = "ai.baseUrl"
        private const val KEY_AI_MODEL = "ai.model"
        private const val KEY_AI_CONFIRM = "ai.confirmPolicy"
        private const val KEY_WATER_GOAL = "water.goalMl"
        private const val KEY_SAVE_PHOTOS = "food.savePhotos"
        private const val KEY_WEIGHT_UNIT = "units.weight"
        private const val KEY_ENERGY_UNIT = "units.energy"
        private const val KEY_DAILY_TIP = "ai.dailyTip"
    }
}
