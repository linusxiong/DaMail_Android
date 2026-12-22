package app.damail.android.feature.settings.appearance

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.damail.android.core.data.settings.ThemeMode
import app.damail.android.core.ui.component.RoundCheck
import app.damail.android.core.ui.theme.AppleColors
import app.damail.android.feature.settings.label
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** Three small pictures of the app (automatic, light, dark), each with its name and a radio mark, as in iOS settings. */
@Composable
internal fun ThemeModePicker(selected: ThemeMode, onSelect: (ThemeMode) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 12.dp).selectableGroup(),
        horizontalArrangement = Arrangement.SpaceEvenly,
    ) {
        ThemeMode.entries.forEach { mode ->
            ThemeModeOption(mode, selected = mode == selected, onClick = { onSelect(mode) }, modifier = Modifier.weight(1f))
        }
    }
}

@Composable
private fun ThemeModeOption(mode: ThemeMode, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = MiuixTheme.colorScheme
    Column(
        modifier
            .clip(RoundedCornerShape(16.dp))
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        val shape = RoundedCornerShape(12.dp)
        Spacer(
            Modifier
                .size(width = 68.dp, height = 132.dp)
                .clip(shape)
                .drawBehind {
                    if (mode != ThemeMode.Dark) miniInbox(LightMini)
                    when (mode) {
                        ThemeMode.Light -> Unit
                        ThemeMode.Dark -> miniInbox(DarkMini)
                        ThemeMode.System -> clipRect(left = size.width / 2) { miniInbox(DarkMini) }
                    }
                }.border(1.dp, colors.outline, shape),
        )
        Text(mode.label(), fontSize = 15.sp, lineHeight = 20.sp, maxLines = 1)
        RoundCheck(selected)
    }
}

private class MiniColors(val page: Color, val title: Color, val text: Color, val line: Color, val bar: Color)

// The pictures show both themes at once, so they cannot take their colors from the current one.
private val LightMini = MiniColors(Color.White, Color(0xFF1C1C1E), Color(0xFFC7C7CC), Color(0xFFE5E5EA), Color(0xFFEFEFF4))
private val DarkMini = MiniColors(Color.Black, Color.White, Color(0xFF636366), Color(0xFF2C2C2E), Color(0xFF2C2C2E))
private val MiniAvatars = listOf(AppleColors.Pink, AppleColors.Teal, AppleColors.Orange, AppleColors.Indigo)

/** The inbox in miniature: a title, four rows, the toolbar. */
private fun DrawScope.miniInbox(colors: MiniColors) {
    val margin = 7.dp.toPx()
    fun bar(color: Color, x: Float, y: Float, width: Float, height: Float) =
        drawRoundRect(color, Offset(x, y), Size(width, height), CornerRadius(height / 2))
    drawRect(colors.page)
    bar(colors.title, margin, 14.dp.toPx(), 28.dp.toPx(), 5.dp.toPx())
    val rowHeight = 20.dp.toPx()
    val textStart = margin + 14.dp.toPx()
    MiniAvatars.forEachIndexed { index, avatar ->
        val top = 26.dp.toPx() + index * rowHeight
        drawCircle(avatar, 5.dp.toPx(), Offset(margin + 5.dp.toPx(), top + rowHeight / 2))
        bar(colors.title, textStart, top + 6.dp.toPx(), 22.dp.toPx(), 2.5.dp.toPx())
        bar(colors.text, textStart, top + 11.5.dp.toPx(), 34.dp.toPx(), 2.5.dp.toPx())
        drawRect(colors.line, Offset(textStart, top + rowHeight), Size(size.width - textStart, 0.5.dp.toPx()))
    }
    bar(colors.bar, margin, size.height - 17.dp.toPx(), size.width - margin * 2, 10.dp.toPx())
}
