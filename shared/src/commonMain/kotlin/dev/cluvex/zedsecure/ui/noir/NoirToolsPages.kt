package dev.cluvex.zedsecure.ui.noir

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.cluvex.zedsecure.shared.resources.Res
import dev.cluvex.zedsecure.shared.resources.ic_zed_mark
import dev.cluvex.zedsecure.ui.glass.GlassIcons
import org.jetbrains.compose.resources.painterResource

@Composable
internal fun NoirToolsVaultActions(
    createLabel: String,
    importLabel: String,
    onCreate: () -> Unit,
    onImport: () -> Unit,
) {
    Column(
        Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        NoirButton(
            text = createLabel,
            onClick = onCreate,
            modifier = Modifier.fillMaxWidth(),
            kind = NoirButtonKind.Accent,
            icon = GlassIcons.Lock,
            height = 54.dp,
        )
        NoirButton(
            text = importLabel,
            onClick = onImport,
            modifier = Modifier.fillMaxWidth(),
            kind = NoirButtonKind.Secondary,
            icon = GlassIcons.Download,
            height = 54.dp,
        )
    }
}

@Composable
internal fun NoirToolsVaultEmpty(title: String, body: String) {
    val c = Noir.colors
    NoirCard(
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 22.dp, vertical = 26.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .size(64.dp)
                .clip(NoirShapes.pill)
                .background(c.raised2)
                .border(1.dp, c.line2, NoirShapes.pill),
            contentAlignment = Alignment.Center,
        ) {
            Icon(GlassIcons.LockShield, contentDescription = null, tint = c.accent, modifier = Modifier.size(28.dp))
        }
        Spacer(Modifier.height(4.dp))
        Text(title, style = NoirType.title(22.sp), color = c.text, textAlign = TextAlign.Center)
        Text(body, style = NoirType.body(14.sp), color = c.text2, textAlign = TextAlign.Center)
    }
}

@Composable
internal fun NoirToolsAboutHero(name: String, version: String, builtOn: String) {
    val c = Noir.colors
    val p = Noir.prefs
    val shape = NoirShapes.card()
    Column(
        Modifier
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .fillMaxWidth()
            .noirTilt(4f)
            .clip(shape)
            .background(c.raised)
            .then(if (p.glow) Modifier.noirGlow(listOf(c.accent), p.glowStrength * 0.8f) else Modifier)
            .border(1.dp, c.line, shape)
            .padding(horizontal = 22.dp, vertical = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Image(
            painterResource(Res.drawable.ic_zed_mark),
            contentDescription = null,
            modifier = Modifier.size(84.dp).clip(RoundedCornerShape(Noir.corner * 0.8f)),
        )
        Spacer(Modifier.height(6.dp))
        Text(NoirType.caps(name), style = NoirType.wide(28.sp), color = c.text, textAlign = TextAlign.Center)
        NoirBadge(version, color = c.onAccent, container = c.accent)
        Text(builtOn, style = NoirType.body(13.5.sp), color = c.text2, textAlign = TextAlign.Center)
    }
}
