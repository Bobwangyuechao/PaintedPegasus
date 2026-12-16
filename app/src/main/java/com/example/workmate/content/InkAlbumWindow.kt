package com.example.workmate.content

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.design.Button
import com.pico.spatial.ui.design.ButtonDefaults
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.foundation.material.backgroundMaterial
import com.pico.spatial.ui.platform.Material
import java.io.IOException
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val albumInk = Color(0xFF293D3B) // design-style: fixed-figma-color album-ink
private val albumSeal = Color(0xFFA13628) // design-style: fixed-figma-color album-seal

@Composable
internal fun InkAlbumWindow(
    album: InkAlbum,
    pageIndex: Int,
    onTurn: (Int) -> Unit,
    onReplay: (AlbumDrawing) -> Unit,
    onClose: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var pages by remember { mutableStateOf<List<InkAlbum.Page>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(album) {
        try {
            pages = withContext(Dispatchers.IO) { album.pages() }
        } catch (_: IOException) {
            error = "图鉴暂时无法打开，请稍后重试。"
        }
    }

    val entries = pages.orEmpty()
    val index = pageIndex.coerceIn(0, entries.lastIndex.coerceAtLeast(0))
    val page = entries.getOrNull(index)
    var drawing by remember(page) { mutableStateOf<AlbumDrawing?>(null) }
    var confirming by remember(page) { mutableStateOf(false) }
    var removing by remember { mutableStateOf(false) }
    var direction by remember { mutableStateOf(1) }
    LaunchedEffect(page) {
        if (page == null) return@LaunchedEffect
        error = null
        try {
            drawing = withContext(Dispatchers.IO) { album.read(page) }
        } catch (_: IOException) {
            error = "这幅作品暂时无法读取。"
        }
    }
    val current = drawing
    val colors = PicoTheme.colorScheme
    val secondary = ButtonDefaults.buttonColors(containerColor = colors.fillTertiary, contentColor = colors.labelPrimary)
    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp).clip(RoundedCornerShape(28.dp))
            .backgroundMaterial(enable = true, style = Material.Regular).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Text("神笔图鉴", style = PicoTheme.typography.titleMedium, color = colors.labelPrimary)
            Spacer(Modifier.weight(1f))
            if (page != null && !confirming) {
                Button(onClick = { confirming = true }, colors = secondary) { Text("移出图鉴") }
            }
            Button(onClick = onClose, enabled = !removing, colors = secondary) { Text("返回描摹") }
        }
        Box(
            Modifier.fillMaxWidth().weight(1f).clip(RoundedCornerShape(16.dp)).background(paperColor),
            contentAlignment = Alignment.Center,
        ) {
            when {
                page != null && current != null -> OpenBook(current, page.createdAt, direction)
                error != null -> Text(error.orEmpty(), color = albumInk)
                pages?.isEmpty() == true -> Text("描完第一幅画，作品会自动收藏在这里。", color = albumInk)
                else -> Text("正在翻开图鉴…", color = albumInk)
            }
        }
        if (page == null) return@Column
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            if (confirming) {
                Text("从图鉴中移除这幅作品？", color = colors.labelPrimary)
                Spacer(Modifier.weight(1f))
                Button(onClick = { confirming = false }, enabled = !removing, colors = secondary) { Text("取消") }
                Button(
                    enabled = !removing,
                    onClick = {
                        removing = true
                        scope.launch {
                            try {
                                withContext(Dispatchers.IO) { album.remove(page) }
                                val remaining = entries - page
                                pages = remaining
                                onTurn(index.coerceAtMost(remaining.lastIndex).coerceAtLeast(0))
                                error = null
                            } catch (_: IOException) {
                                confirming = false
                                error = "移除失败，请重试。"
                            } finally {
                                removing = false
                            }
                        }
                    },
                ) { Text("确认移除") }
            } else {
                if (entries.size > 1) {
                    Button(
                        onClick = {
                            direction = -1
                            onTurn(index - 1)
                        },
                        colors = secondary,
                        enabled = index > 0,
                    ) { Text("上一页") }
                    Text("${index + 1} / ${entries.size}", color = colors.labelPrimary)
                    Button(
                        onClick = {
                            direction = 1
                            onTurn(index + 1)
                        },
                        colors = secondary,
                        enabled = index < entries.lastIndex,
                    ) { Text("下一页") }
                }
                if (current != null && error != null) Text(error.orEmpty(), color = colors.labelPrimary)
                Spacer(Modifier.weight(1f))
                if (current != null) Button(onClick = { onReplay(current) }) { Text("召唤${current.pet.archiveName}") }
            }
        }
    }
}

@Composable
private fun OpenBook(drawing: AlbumDrawing, createdAt: Long, direction: Int) {
    val date = remember(createdAt) {
        Instant.ofEpochMilli(createdAt).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("yyyy 年 M 月 d 日  HH:mm"))
    }
    val palette = remember(drawing) {
        val used = drawing.strokes.map { it.color }.toSet()
        BRUSH_COLORS.filter { it.argb in used }
    }
    var progress by remember(drawing) { mutableStateOf(0f) }
    LaunchedEffect(drawing) {
        val start = withFrameNanos { it }
        while (progress < 1f) {
            progress = withFrameNanos { ((it - start) / 280_000_000f).coerceIn(0f, 1f) }
        }
    }
    Row(
        Modifier.fillMaxSize().graphicsLayer {
            val remaining = (1f - progress) * (1f - progress)
            rotationY = 16f * direction * remaining
            alpha = 1f - remaining
        },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Canvas(
            Modifier.weight(2f).fillMaxHeight().semantics { contentDescription = "${drawing.pet.archiveName}的原画" }
        ) {
            val width = minOf(size.width, size.height * 1.55f)
            val height = width / 1.55f
            translate((size.width - width) / 2, (size.height - height) / 2) {
                drawing.strokes.forEach { drawStroke(it, width, height) }
            }
        }
        Canvas(Modifier.width(40.dp).fillMaxHeight()) {
            drawRect(Brush.horizontalGradient(listOf(
                Color.Transparent, albumInk.copy(alpha = .10f), Color.White.copy(alpha = .66f), Color.Transparent,
            )))
        }
        Column(
            Modifier.weight(1f).padding(horizontal = 22.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(drawing.pet.archiveName, color = albumInk, fontSize = 32.sp, fontWeight = FontWeight.Bold)
                Box(Modifier.size(30.dp).clip(RoundedCornerShape(6.dp)).background(albumSeal), contentAlignment = Alignment.Center) {
                    Text(drawing.pet.label, color = paperColor, fontWeight = FontWeight.Bold)
                }
            }
            Text(date, color = albumInk.copy(alpha = .8f), style = PicoTheme.typography.bodySmall)
            Canvas(Modifier.fillMaxWidth().height(26.dp).semantics {
                contentDescription = "画作用色 " + palette.joinToString("、") { it.name }
            }) {
                val diameter = minOf(size.height, size.width / (palette.size.coerceAtLeast(1) * 1.35f))
                palette.forEachIndexed { i, brush ->
                    drawCircle(Color(brush.argb), diameter / 2f, Offset((i * 1.35f + .5f) * diameter, center.y))
                }
            }
        }
    }
}
