package app.kilo.sources

import app.kilo.i18n.tr
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.kilo.ui.theme.KiloTheme

/** Health Connect opens this page to show how Kilo uses the data it reads. */
class HealthPermissionsActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            KiloTheme {
                val c = KiloTheme.colors
                Column(
                    Modifier.fillMaxSize().background(c.background).safeDrawingPadding().padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Text(tr("Kilo 如何使用健康数据", "How Kilo uses health data"), fontSize = 22.sp, fontWeight = FontWeight.Bold, color = c.ink)
                    listOf(
                        tr("读取体重、体脂、骨量、水分和基础代谢,记入身体记录。", "Reads weight, body fat, bone mass, body water and BMR into your body records."),
                        tr("读取步数、活动热量和训练记录,计算今日消耗。", "Reads steps, active calories and workouts to work out today's burn."),
                        tr("数据只保存在这台手机上,不上传、不共享,也不写回 Health Connect。", "The data stays on this phone. It isn't uploaded, shared or written back to Health Connect."),
                        tr("可以随时在 Health Connect 中撤销授权。", "You can revoke access in Health Connect at any time."),
                    ).forEach { Text(it, fontSize = 15.sp, color = c.ink, lineHeight = 22.sp) }
                }
            }
        }
    }
}
