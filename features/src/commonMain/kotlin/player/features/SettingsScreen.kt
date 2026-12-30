package player.features

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.clickable
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.style.TextOverflow
import player.core.domain.SpotifyHome
import player.core.domain.SpotifyState
import player.designsystem.DetailText
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import player.designsystem.AppTheme
import player.designsystem.Choices
import player.designsystem.Place
import player.designsystem.PlayerIcons
import player.designsystem.SwitchRow
import player.designsystem.ThemeMode
import player.designsystem.cardSurface
import player.designsystem.look
import player.designsystem.tightScale

@Composable
internal fun SettingsScreen(account: SpotifyState, home: SpotifyHome?, navigator: Navigator) {
    val look = look
    val links = LocalUriHandler.current
    Column {
        TopBar("Ajustes", navigator)
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = LocalBottomSpace.current + 16.dp).widthIn(max = 640.dp),
            Arrangement.spacedBy(10.dp),
        ) {
            if (account.supported) Row(
                Modifier.fillMaxWidth().cardSurface().clickable { navigator.open(Screen.SpotifySetup) }.padding(16.dp),
                Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
            ) {
                val photo = home?.photoUrl
                if (photo != null) ProfilePhoto(photo, 56.dp) else Icon(PlayerIcons.Person, null, Modifier.size(40.dp))
                Column(Modifier.weight(1f)) {
                    Text(if (account.signedIn) home?.name ?: "Sua conta" else "Entrar no Spotify", style = look.type.item.copy(fontSize = 19.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    DetailText(if (account.signedIn) "Spotify · conta e som" else "Precisa de uma conta Premium")
                }
            }
            SettingsCard(PlayerIcons.Palette, "Aparência", "Tema, modo claro ou escuro e visuais leves", Modifier.fillMaxWidth()) { navigator.open(Screen.Appearance) }
            Row(Modifier.height(IntrinsicSize.Max), Arrangement.spacedBy(10.dp)) {
                SettingsCard(PlayerIcons.Equalizer, "Equalizador", "Som e diagnóstico", Modifier.weight(1f).fillMaxHeight()) { navigator.open(Screen.Diagnostics) }
                SettingsCard(PlayerIcons.OpenOutside, "Código aberto", "Projeto no GitHub", Modifier.weight(1f).fillMaxHeight()) { links.openUri("https://github.com/jrdev95/voltz-music") }
            }
        }
    }
}

@Composable
private fun SettingsCard(icon: ImageVector, title: String, detail: String, modifier: Modifier, onClick: () -> Unit) {
    val look = look
    Column(modifier.cardSurface().clickable(role = Role.Button, onClick = onClick).padding(18.dp)) {
        Icon(icon, null, Modifier.size(26.dp), tint = if (look.theme == AppTheme.NOTHING) look.colors.accent else look.colors.text)
        Text(title, Modifier.padding(top = 22.dp), style = look.type.item)
        DetailText(detail, Modifier.padding(top = 3.dp), maxLines = 3)
    }
}

@Composable
internal fun AppearanceScreen(host: AppearanceHost, navigator: Navigator) {
    val look = look
    val choice = host.choice
    Column {
        TopBar("Aparência", navigator)
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = LocalBottomSpace.current + 16.dp).widthIn(max = 640.dp)) {
            SectionTitle("Estilo")
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp).selectableGroup(), Arrangement.spacedBy(10.dp)) {
                AppTheme.entries.forEach { theme ->
                    ThemeCard(theme, choice.theme == theme, Modifier.weight(1f)) { host.change(choice.copy(theme = theme)) }
                }
            }
            SectionTitle("Exibição")
            Column(Modifier.padding(horizontal = 16.dp), Arrangement.spacedBy(if (look.theme == AppTheme.MATERIAL) 3.dp else 10.dp)) {
                Column(Modifier.cardSurface(Place.FIRST).padding(16.dp)) {
                    Text("Modo", Modifier.padding(bottom = 12.dp), style = look.type.item)
                    Choices(ThemeMode.entries, choice.mode, { it.label }, { host.change(choice.copy(mode = it)) })
                }
                SwitchRow(
                    "Preto puro", if (look.dark) "Fundo totalmente preto, ideal para telas AMOLED" else "Disponível no modo escuro",
                    choice.pureBlack && look.dark, { host.change(choice.copy(pureBlack = it)) }, Modifier.cardSurface(Place.MIDDLE), enabled = look.dark,
                )
                SwitchRow(
                    "Visuais leves", "Sem ondas nem vidro curvo, e com troca de tema simples",
                    choice.lite, { host.change(choice.copy(lite = it)) }, Modifier.cardSurface(Place.LAST),
                )
            }
        }
    }
}

@Composable
private fun ThemeCard(theme: AppTheme, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val look = look
    val corner = if (look.theme == AppTheme.NOTHING) 14.dp else 28.dp
    val ring = if (look.theme == AppTheme.HYPER) look.colors.text else look.colors.accent
    Column(
        modifier.cardSurface().then(if (selected) Modifier.border(2.dp, ring, RoundedCornerShape(corner)) else Modifier)
            .selectable(selected, role = Role.RadioButton, onClick = onClick).padding(10.dp),
    ) {
        Canvas(Modifier.fillMaxWidth().height(96.dp).clip(RoundedCornerShape(if (look.theme == AppTheme.NOTHING) 8.dp else 18.dp))) { sample(theme) }
        Row(Modifier.padding(start = 3.dp, top = 9.dp).height(22.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(theme.label, Modifier.weight(1f), style = look.type.item.copy(fontSize = 14.sp * tightScale()), maxLines = 1, softWrap = false)
            if (selected) Icon(PlayerIcons.Check, null, Modifier.size(18.dp), tint = ring) else Spacer(Modifier.size(1.dp))
        }
    }
}

/** Uma amostra de cada tema, sempre nas cores do desenho original. */
private fun DrawScope.sample(theme: AppTheme) {
    fun dp(value: Int) = value.dp.toPx()
    when (theme) {
        AppTheme.HYPER -> {
            drawRect(Color(0xFF0A2229))
            drawRect(Brush.radialGradient(listOf(Color(0xFF1F7F86), Color(0x001F7F86)), Offset(0f, size.height * 0.9f), size.width))
            drawRect(Brush.radialGradient(listOf(Color(0xFFF0714A), Color(0x00F0714A)), Offset(size.width * 0.9f, size.height * 0.1f), size.width * 0.8f))
            val bar = Offset(dp(9), size.height - dp(42))
            val room = Size(size.width - dp(18), dp(30))
            drawRoundRect(Color(0x33FFFFFF), bar, room, CornerRadius(dp(15)))
            drawRoundRect(Color(0x99FFFFFF), bar, room, CornerRadius(dp(15)), Stroke(1.dp.toPx()))
            drawCircle(Color(0xB3FFFFFF), dp(9), Offset(size.width / 2, bar.y + dp(15)))
        }
        AppTheme.NOTHING -> {
            drawRect(Color.Black)
            val step = (size.width - dp(16)) / 11
            listOf(10, 18, 14, 26, 34, 24, 40, 30, 20, 28, 16).forEachIndexed { i, high ->
                val block = dp(4)
                repeat(high / 5) { j -> drawRect(if (i < 6) Color(0xFFD71921) else Color(0xFF555555), Offset(dp(8) + i * step, size.height - dp(40) - j * dp(5)), Size(minOf(step * 0.72f, dp(5)), block)) }
            }
            drawRoundRect(Color(0xFFD71921), Offset(size.width * 0.28f, size.height - dp(28)), Size(size.width * 0.44f, dp(18)), CornerRadius(dp(9)))
        }
        AppTheme.MATERIAL -> {
            drawRect(Color(0xFF1D2022))
            drawCircle(Color(0xFFFFD45E), dp(17), Offset(dp(29), dp(29)))
            val top = size.height - dp(44)
            drawRoundRect(Color(0xFF1F6470), Offset(dp(10), top), Size(dp(24), dp(34)), CornerRadius(dp(12)))
            drawRoundRect(Color(0xFFFF8B66), Offset(dp(38), top), Size(size.width - dp(48), dp(34)), CornerRadius(dp(13)))
        }
    }
}
