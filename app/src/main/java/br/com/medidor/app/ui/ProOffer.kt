package br.com.medidor.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val ProInk = Color(0xFF14251F)
private val ProLime = Color(0xFFC0F565)
private val ProSoftLime = Color(0xFFE8F9D0)
private val ProPage = Color(0xFFF7F8F5)
private val ProMuted = Color(0xFF5F6B63)
private val ProOnInk = Color(0xFFEAF3EC)
private val ProOnInkMuted = Color(0xFFB4C3B9)

private enum class ProFeature(val title: String, val description: String) {
    SCANNER("Scanner 3D", "Transforme fotos de um objeto em modelo 3D e exporte em OBJ."),
    ARCHITECT("Modo Arquiteto", "Leve a planta para 3D, com vários andares e maquete em AR."),
    COUNT("Contar peças", "Aponte a câmera e conte peças parecidas com ajuda do app."),
    TANK("Tanques pela câmera", "Meça o tanque com a câmera e siga direto para o cálculo.")
}

/** Purchase page. It only shows the state it receives, so it can be checked without the store. */
@Composable
internal fun ProOffer(
    owned: Boolean,
    price: String?,
    busy: Boolean,
    pending: Boolean,
    message: String?,
    buyEnabled: Boolean,
    restoreEnabled: Boolean,
    onBuy: () -> Unit,
    onRestore: () -> Unit,
    onBack: () -> Unit
) {
    BoxWithConstraints(Modifier.fillMaxSize().background(ProPage)) {
        // On short screens or with large text the purchase area scrolls instead of covering the page.
        val fontScale = LocalDensity.current.fontScale
        val fixedPurchase = maxHeight >= 480.dp && fontScale <= 1.3f
        val compact = maxWidth < 340.dp * fontScale
        val purchase: @Composable () -> Unit = {
            PurchasePanel(compact, owned, price, busy, pending, message, buyEnabled, restoreEnabled, onBuy, onRestore)
        }
        Column(Modifier.fillMaxSize()) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                Column(
                    Modifier.padding(horizontal = 18.dp).padding(bottom = 18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    TextButton(onClick = onBack) { Text("‹ Voltar", color = ProInk) }
                    ProHero(owned, showCube = !compact)
                    Text(if (owned) "Liberado para você" else "O que você desbloqueia",
                        color = ProInk, fontSize = 18.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(top = 8.dp))
                    ProFeature.entries.forEach { FeatureCard(it) }
                    Text("Use a mesma conta da Google Play para restaurar. Pagamentos pendentes só liberam o Pro após confirmação.",
                        color = ProMuted, fontSize = 12.sp, lineHeight = 17.sp)
                }
                if (!fixedPurchase) purchase()
            }
            if (fixedPurchase) purchase()
        }
    }
}

@Composable
private fun ProHero(owned: Boolean, showCube: Boolean) {
    Row(
        Modifier.fillMaxWidth()
            .background(Brush.linearGradient(listOf(Color(0xFF2F5038), ProInk)), RoundedCornerShape(24.dp))
            .padding(20.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(if (owned) "PRO ATIVADO" else "PRO COMPLETO",
                color = ProInk, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp,
                modifier = Modifier.background(ProLime, RoundedCornerShape(50))
                    .padding(horizontal = 11.dp, vertical = 5.dp))
            Text(if (owned) "Tudo pronto para usar" else "Do objeto ao projeto, direto da câmera",
                color = Color.White, fontSize = 24.sp, lineHeight = 29.sp, fontWeight = FontWeight.Bold)
            Text(if (owned) "O Pro está ativo nesta conta da Google Play."
                else "Quatro ferramentas profissionais em uma única compra.",
                color = ProOnInkMuted, fontSize = 14.sp, lineHeight = 20.sp)
        }
        if (showCube) {
            Spacer(Modifier.width(12.dp))
            Canvas(Modifier.size(width = 104.dp, height = 124.dp)) { drawMeasuredCube() }
        }
    }
}

@Composable
private fun FeatureCard(feature: ProFeature) {
    Row(
        Modifier.fillMaxWidth().background(Color.White, RoundedCornerShape(17.dp)).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(46.dp).background(ProSoftLime, RoundedCornerShape(13.dp)),
            contentAlignment = Alignment.Center) {
            Canvas(Modifier.size(26.dp)) { drawFeature(feature) }
        }
        Column(Modifier.weight(1f).padding(start = 13.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(feature.title, color = ProInk, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Text(feature.description, color = ProMuted, fontSize = 13.sp, lineHeight = 18.sp)
        }
    }
}

@Composable
private fun PurchasePanel(
    compact: Boolean, owned: Boolean, price: String?, busy: Boolean, pending: Boolean, message: String?,
    buyEnabled: Boolean, restoreEnabled: Boolean, onBuy: () -> Unit, onRestore: () -> Unit
) {
    Column(
        Modifier.fillMaxWidth()
            .background(ProInk, RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
            .padding(horizontal = 20.dp).padding(top = 16.dp, bottom = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        if (!owned) {
            val priceText: @Composable (Modifier) -> Unit = { modifier ->
                Text(price ?: "Preço na Google Play", color = Color.White, fontWeight = FontWeight.Bold,
                    fontSize = if (price != null) 28.sp else 17.sp, modifier = modifier)
            }
            if (compact) {
                priceText(Modifier)
                Text("Pagamento único, sem mensalidade", color = ProLime, fontSize = 13.sp,
                    lineHeight = 18.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center)
            } else Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                priceText(Modifier.weight(1f))
                Text("Pagamento único\nSem mensalidade", color = ProLime, fontSize = 13.sp,
                    lineHeight = 18.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.End)
            }
            Spacer(Modifier.height(12.dp))
        }
        message?.let {
            Text(it, color = ProOnInk, fontSize = 13.sp, lineHeight = 18.sp, textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp))
        }
        if (!owned) {
            Button(
                onClick = onBuy,
                enabled = buyEnabled,
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = ProLime, contentColor = ProInk,
                    disabledContainerColor = Color(0xFF34472E), disabledContentColor = ProOnInkMuted)
            ) {
                if (busy) {
                    CircularProgressIndicator(Modifier.size(18.dp), color = ProOnInkMuted, strokeWidth = 2.dp)
                    Spacer(Modifier.width(10.dp))
                }
                Text(when {
                    busy -> "Conferindo…"
                    pending -> "Aguardando pagamento"
                    price != null -> "Desbloquear o Pro"
                    else -> "Comprar pela Google Play"
                }, fontSize = 17.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            }
        } else if (busy) {
            Text("Conferindo a Google Play…", color = ProOnInkMuted, fontSize = 13.sp)
        }
        TextButton(onClick = onRestore, enabled = restoreEnabled,
            colors = ButtonDefaults.textButtonColors(contentColor = ProOnInk,
                disabledContentColor = Color(0xFF84958A))) {
            Text("Restaurar compra", fontSize = 14.sp)
        }
    }
}

/** Isometric cube with a dimension line, the same idea as the measuring overlays. */
private fun DrawScope.drawMeasuredCube() {
    val halfWidth = size.width * .42f
    val slope = halfWidth * .56f
    val side = size.height * .42f
    val center = Offset(size.width / 2, size.height * .44f)
    val top = center.copy(y = center.y - 2 * slope)
    val left = Offset(center.x - halfWidth, center.y - slope)
    val right = Offset(center.x + halfWidth, center.y - slope)
    fun Offset.down() = copy(y = y + side)
    drawPath(shape(listOf(top, right, center, left)), ProLime)
    drawPath(shape(listOf(left, center, center.down(), left.down())), ProLime.copy(alpha = .55f))
    drawPath(shape(listOf(center, right, right.down(), center.down())), ProLime.copy(alpha = .28f))

    val gap = 9.dp.toPx()
    val start = left.down().let { it.copy(y = it.y + gap) }
    val end = center.down().let { it.copy(y = it.y + gap) }
    drawLine(Color.White, start, end, 2.dp.toPx(), StrokeCap.Round)
    listOf(start, end).forEach { drawCircle(Color.White, 3.5.dp.toPx(), it) }
}

private fun DrawScope.drawFeature(feature: ProFeature) {
    val stroke = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
    fun at(x: Float, y: Float) = Offset(size.width * x, size.height * y)
    fun line(from: Offset, to: Offset) = drawLine(ProInk, from, to, stroke.width, StrokeCap.Round)
    when (feature) {
        ProFeature.SCANNER -> {
            drawPath(shape(listOf(at(.5f, .05f), at(.9f, .27f), at(.9f, .73f), at(.5f, .95f), at(.1f, .73f), at(.1f, .27f))),
                ProInk, style = stroke)
            line(at(.1f, .27f), at(.5f, .5f))
            line(at(.9f, .27f), at(.5f, .5f))
            line(at(.5f, .5f), at(.5f, .95f))
        }
        ProFeature.ARCHITECT -> {
            drawPath(shape(listOf(at(.5f, .06f), at(.94f, .44f), at(.94f, .94f), at(.06f, .94f), at(.06f, .44f))),
                ProInk, style = stroke)
            line(at(.06f, .6f), at(.94f, .6f))
            line(at(.5f, .6f), at(.5f, .94f))
        }
        ProFeature.COUNT -> {
            listOf(at(.22f, .22f), at(.78f, .22f), at(.22f, .78f)).forEach {
                drawCircle(ProInk, size.width * .17f, it, style = stroke)
            }
            drawCircle(ProInk, size.width * .2f, at(.78f, .78f))
        }
        ProFeature.TANK -> {
            val oval = Size(size.width * .8f, size.height * .26f)
            drawOval(ProInk, at(.1f, .05f), oval, style = stroke)
            line(at(.1f, .18f), at(.1f, .82f))
            line(at(.9f, .18f), at(.9f, .82f))
            drawArc(ProInk, 0f, 180f, false, at(.1f, .69f), oval, style = stroke)
            drawArc(ProInk, 0f, 180f, false, at(.1f, .37f), oval, style = stroke)
        }
    }
}

private fun shape(points: List<Offset>) = Path().apply {
    points.forEachIndexed { index, point ->
        if (index == 0) moveTo(point.x, point.y) else lineTo(point.x, point.y)
    }
    close()
}
