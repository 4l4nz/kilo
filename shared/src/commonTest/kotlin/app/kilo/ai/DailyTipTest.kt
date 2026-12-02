package app.kilo.ai

import app.kilo.data.InMemorySecretStore
import app.kilo.data.SettingsRepository
import app.kilo.data.db.SettingDao
import app.kilo.data.db.SettingEntity
import app.kilo.domain.EnergyUnit
import app.kilo.domain.Units
import app.kilo.domain.WeightUnit
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

private class MapSettingDao : SettingDao {
    val values = MutableStateFlow<Map<String, String>>(emptyMap())
    override fun observe(key: String): Flow<String?> = values.map { it[key] }
    override suspend fun get(key: String): String? = values.value[key]
    override suspend fun put(setting: SettingEntity) {
        values.value = values.value + (setting.key to setting.value)
    }
    override suspend fun remove(key: String) {
        values.value = values.value - key
    }
}

class DailyTipTest {
    private val facts = TipFacts(
        epochDay = 20781, clock = "15:20", budget = 1600, intake = 900, exercise = 110,
        proteinG = 60, proteinTargetG = 166, carbsG = 100, carbsTargetG = 135, fatG = 30, fatTargetG = 44,
        mealsLogged = listOf("早餐", "午餐"), waterMl = 750, waterGoalMl = 2000,
        trained = true, plannedTraining = null, weighed = false, units = Units(),
    )

    private suspend fun service(reply: String = "晚餐多吃点鸡胸,蛋白质还差 106 g"): Triple<DailyTipService, MapSettingDao, () -> Int> {
        var calls = 0
        val engine = MockEngine {
            calls++
            respond("""{"choices":[{"message":{"role":"assistant","content":"$reply"}}]}""", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
        }
        val dao = MapSettingDao()
        val settings = SettingsRepository(dao, InMemorySecretStore())
        settings.saveAiConfig(AiConfig(AiProvider.OPENAI_COMPATIBLE, "https://example.test/v1", "test-model", ConfirmPolicy.ALWAYS))
        return Triple(DailyTipService(OpenAiCompatibleClient(createHttpClient(engine)), settings, dao), dao) { calls }
    }

    @Test
    fun factsUseTheDisplayUnits() {
        val text = DailyTipPrompt.facts(facts.copy(units = Units(WeightUnit.KG, EnergyUnit.KJ)))
        assertTrue("预算 6,694 千焦" in text, text)
        assertTrue("已记录的餐:早餐、午餐" in text, text)
        assertTrue("今天已训练" in text, text)
    }

    @Test
    fun cleanKeepsOneUnquotedLine() {
        assertEquals("多喝水", DailyTipPrompt.clean("\n“多喝水”\n第二行"))
        assertNull(DailyTipPrompt.clean("  "))
        assertEquals(61, DailyTipPrompt.clean("好".repeat(80))!!.length)
    }

    @Test
    fun sameRecordReusesTheCachedTip() = runTest {
        val (tips, _, calls) = service()
        assertEquals("晚餐多吃点鸡胸,蛋白质还差 106 g", tips.tip(facts))
        assertEquals("晚餐多吃点鸡胸,蛋白质还差 106 g", tips.tip(facts.copy(clock = "15:40", intake = 950)))
        assertEquals(1, calls())
        tips.tip(facts.copy(mealsLogged = listOf("早餐", "午餐", "晚餐"), intake = 1500))
        assertEquals(2, calls())
    }

    @Test
    fun offMeansNoRequest() = runTest {
        val (tips, dao, calls) = service()
        dao.put(SettingEntity("ai.dailyTip", "false"))
        assertNull(tips.tip(facts))
        assertEquals(0, calls())
    }
}
