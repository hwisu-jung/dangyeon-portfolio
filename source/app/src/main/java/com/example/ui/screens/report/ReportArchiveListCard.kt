package com.example.ui.screens.report

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.example.R
import com.example.data.local.entity.ReportInsight
import com.example.ui.theme.*
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
internal fun ReportArchiveListCard(insight: ReportInsight, onClick: () -> Unit) {
    val (titleHeight, summaryHeight) = archiveTextHeights()
    ArchiveCardFrame(onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            val (image, label) = when (archiveThumbnail(insight.score)) {
                ArchiveThumbnail.GOOD -> R.drawable.img_report_archive_good to "양호"
                ArchiveThumbnail.WATCH -> R.drawable.img_report_archive_watch to "주의"
                ArchiveThumbnail.CARE -> R.drawable.img_report_archive_care to "관리 필요"
                ArchiveThumbnail.DEFAULT -> R.drawable.img_report_archive_default to "기본 리포트"
            }
            Image(painterResource(image), label, Modifier.size(84.dp), contentScale = ContentScale.Fit)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(Modifier.height(titleHeight), verticalAlignment = Alignment.CenterVertically) {
                    Text(insight.title, modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
                        color = Slate900, minLines = 1, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.width(6.dp))
                    val (tag, tint) = when (archiveThumbnail(insight.score)) {
                        ArchiveThumbnail.GOOD -> "양호" to AppleBlue
                        ArchiveThumbnail.WATCH -> "주의" to AppleOrange
                        ArchiveThumbnail.CARE -> "관리 필요" to AppleRed
                        ArchiveThumbnail.DEFAULT -> "기본" to Slate500
                    }
                    Text(tag, modifier = Modifier.background(tint.copy(alpha = .12f), RoundedCornerShape(6.dp))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                        color = if (archiveThumbnail(insight.score) == ArchiveThumbnail.WATCH) Slate700 else tint,
                        style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, maxLines = 1)
                }
                Spacer(Modifier.height(4.dp))
                Text(insight.summary, modifier = Modifier.height(summaryHeight), style = MaterialTheme.typography.bodyMedium, color = Slate600,
                    minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        Spacer(Modifier.height(8.dp))
        HorizontalDivider(color = Slate100)
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            val issued = DateTimeFormatter.ofPattern("MM.dd HH:mm")
                .format(Instant.ofEpochMilli(insight.timestamp).atZone(ZoneId.systemDefault()))
            Text("${insight.periodDays}일 리포트  $issued", Modifier.weight(1f),
                style = MaterialTheme.typography.labelMedium, color = Slate600,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, modifier = Modifier.size(18.dp), tint = Slate600)
        }
    }
}

@Composable
private fun ArchiveCardFrame(onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Column(Modifier.fillMaxWidth()
        .shadow(8.dp, shape, spotColor = Color.Black.copy(alpha = .05f), ambientColor = Color.Black.copy(alpha = .02f))
        .clip(shape).background(Color.White)
        .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
        .padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 10.dp), content = content)
}

@Composable
internal fun ReportArchiveSkeleton() {
    val (titleHeight, summaryHeight) = archiveTextHeights()
    ArchiveCardFrame {
        Row(Modifier.semantics { contentDescription = "리포트 불러오는 중" }, verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(84.dp).background(Slate100, RoundedCornerShape(12.dp)))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(" ", Modifier.fillMaxWidth(.7f).height(titleHeight).background(Slate100), style = MaterialTheme.typography.titleMedium, minLines = 1, maxLines = 1)
                Spacer(Modifier.height(4.dp))
                Text(" ", Modifier.fillMaxWidth().height(summaryHeight).background(Slate100), style = MaterialTheme.typography.bodyMedium, minLines = 2, maxLines = 2)
            }
        }
        Spacer(Modifier.height(8.dp))
        HorizontalDivider(color = Slate100)
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(" ", Modifier.weight(1f).background(Slate100), style = MaterialTheme.typography.labelMedium)
            Spacer(Modifier.size(18.dp))
        }
    }
}

// Measure a shared Korean/Latin sample, rather than each report's text. Empty text
// has different fallback font metrics and must occupy the same reserved area.
@Composable
private fun archiveTextHeights(): Pair<Dp, Dp> {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val title = measurer.measure("한글 Ag", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold))
    val summary = measurer.measure("한글 Ag\n한글 Ag", style = MaterialTheme.typography.bodyMedium)
    return with(density) { title.size.height.toDp() to summary.size.height.toDp() }
}
