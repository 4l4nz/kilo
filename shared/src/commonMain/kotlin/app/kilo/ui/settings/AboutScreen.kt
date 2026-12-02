package app.kilo.ui.settings

import app.kilo.i18n.tr
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalUriHandler
import app.kilo.ui.components.DetailScreen
import app.kilo.ui.components.GroupLabel
import app.kilo.ui.components.SettingGroup
import app.kilo.ui.components.SettingRow

/** The app's version name ("0.2.0-beta.4"), provided by the Android shell. */
val LocalAppVersion = staticCompositionLocalOf { "" }

/** Where the bundled data, pictures and assets come from, and under which terms. */
private val sources = listOf(
    tr("食物库", "Food library") to listOf(
        tr("营养数据", "Nutrition") to tr("USDA FoodData Central · 公有领域", "USDA FDC · public domain"),
        tr("成品菜", "Dishes") to tr("按菜谱计算", "Calculated from recipes"),
        tr("食物图片", "Food pictures") to tr("Google Gemini 生成", "Generated with Google Gemini"),
    ),
    tr("开源素材", "Open-source assets") to listOf(
        tr("动作库与训练算法", "Exercises & algorithms") to "openGym · AGPL-3.0",
        tr("S400 体脂算法", "S400 body composition") to "openScale · GPL-3.0",
        tr("动作照片", "Photos") to tr("free-exercise-db · 公有领域", "free-exercise-db · public domain"),
        tr("肌肉图", "Muscle map") to "MuscleMap · MIT",
        tr("图标", "Icons") to "Lucide · ISC",
        tr("服务商标志", "Provider logos") to "Lobe Icons · MIT",
        tr("字体", "Font") to "Space Grotesk · OFL 1.1",
    ),
)

private const val SOURCE_URL = "https://github.com/4l4nz/kilo"
private const val LICENSE_URL = "https://www.gnu.org/licenses/agpl-3.0.html"

@Composable
fun AboutScreen(onBack: () -> Unit) {
    val uri = LocalUriHandler.current
    DetailScreen(title = tr("关于", "About"), onBack = onBack) {
        SettingGroup {
            SettingRow(title = tr("版本", "Version"), value = LocalAppVersion.current.ifEmpty { "—" }, showDivider = false, chevron = false)
            // The AGPL's "Appropriate Legal Notices": the licence, where the source is, and no warranty.
            SettingRow(title = tr("开源许可", "License"), value = "AGPL-3.0", onClick = { uri.openUri(LICENSE_URL) })
            SettingRow(title = tr("源代码", "Source code"), value = "GitHub", onClick = { uri.openUri(SOURCE_URL) })
            SettingRow(title = tr("担保", "Warranty"), value = tr("不提供任何担保", "None"), chevron = false)
        }
        sources.forEach { (group, rows) ->
            GroupLabel(group)
            SettingGroup {
                rows.forEachIndexed { i, (title, value) ->
                    SettingRow(title = title, value = value, showDivider = i > 0, chevron = false)
                }
            }
        }
    }
}
