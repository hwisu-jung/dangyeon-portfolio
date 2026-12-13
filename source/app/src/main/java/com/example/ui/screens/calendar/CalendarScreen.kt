package com.example.ui.screens.calendar

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.example.data.clinical.GlucoseRangeAssessment
import com.example.data.clinical.assessType2GlucoseRange
import com.example.data.local.entity.GlucoseRecord
import com.example.data.local.entity.LifestyleRecord
import com.example.data.local.entity.MedicationLog
import com.example.ui.screens.report.ArchiveInsightCard
import com.example.ui.theme.*
import com.example.util.DateUtils
import com.example.util.visibleUserMemo
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.*
import kotlin.math.abs

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CalendarScreen(
    onNavigateBack: () -> Unit,
    viewModel: CalendarViewModel = viewModel(factory = CalendarViewModel.Factory)
) {
    val uiState by viewModel.uiState.collectAsState()
    
    val initialYear = remember { Calendar.getInstance().get(Calendar.YEAR) }
    val initialMonth = remember { Calendar.getInstance().get(Calendar.MONTH) }
    val baseTotalMonths = remember { initialYear * 12 + initialMonth }
    val initialPage = 1200
    
    val pagerState = rememberPagerState(initialPage = initialPage, pageCount = { 2400 })
    val coroutineScope = rememberCoroutineScope()
    
    var showMonthYearPicker by remember { mutableStateOf(false) }
    var pickerYear by remember { mutableIntStateOf(initialYear) }
    var pickerMonth by remember { mutableIntStateOf(initialMonth) }
    var pickerDay by remember { mutableIntStateOf(Calendar.getInstance().get(Calendar.DAY_OF_MONTH)) }
    var pendingPickerDate by remember { mutableStateOf<String?>(null) }
    
    val currentPage = pagerState.currentPage
    val currentTotalMonths = baseTotalMonths + (currentPage - initialPage)
    val currentYear = currentTotalMonths / 12
    val currentMonth = currentTotalMonths % 12
    
    LaunchedEffect(currentYear, currentMonth) {
        viewModel.updateVisibleMonth(currentYear, currentMonth)
    }
    
    // Synchronize selectedDate when swiping between pages
    LaunchedEffect(currentPage) {
        val targetTotalMonths = baseTotalMonths + (currentPage - initialPage)
        val y = targetTotalMonths / 12
        val m = targetTotalMonths % 12
        val monthPrefix = String.format(Locale.US, "%04d-%02d", y, m + 1)
        val newDate = pendingPickerDate
            ?.takeIf { it.startsWith(monthPrefix) }
            ?: if (currentPage == initialPage) {
                DateUtils.getCurrentDateString()
            } else {
                "$monthPrefix-01"
            }
        pendingPickerDate = null
        viewModel.selectDate(newDate)
    }

    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text("캘린더", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = Slate900) },
                colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                    containerColor = BackgroundColor
                )
            )
        },
        containerColor = BackgroundColor,
        contentWindowInsets = WindowInsets(0, 0, 0, 0)
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp),
            contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                CalendarCard(
                    pagerState = pagerState,
                    baseTotalMonths = baseTotalMonths,
                    initialPage = initialPage,
                    selectedDate = uiState.selectedDate,
                    medicationAdherenceByDate = uiState.medicationAdherenceByDate,
                    onDateSelected = { dateStr -> viewModel.selectDate(dateStr) },
                    onMonthYearClick = {
                        val selectedCalendar = runCatching {
                            Calendar.getInstance().apply {
                                time = SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(uiState.selectedDate)!!
                            }
                        }.getOrElse {
                            Calendar.getInstance().apply {
                                set(Calendar.YEAR, currentYear)
                                set(Calendar.MONTH, currentMonth)
                                set(Calendar.DAY_OF_MONTH, 1)
                            }
                        }
                        pickerYear = selectedCalendar.get(Calendar.YEAR)
                        pickerMonth = selectedCalendar.get(Calendar.MONTH)
                        pickerDay = selectedCalendar.get(Calendar.DAY_OF_MONTH)
                        showMonthYearPicker = true
                    },
                    onPrevMonth = {
                        coroutineScope.launch {
                            val targetPage = pagerState.currentPage - 1
                            if (targetPage >= 0) {
                                pagerState.animateScrollToPage(targetPage)
                            }
                        }
                    },
                    onNextMonth = {
                        coroutineScope.launch {
                            val targetPage = pagerState.currentPage + 1
                            if (targetPage < 2400) {
                                pagerState.animateScrollToPage(targetPage)
                            }
                        }
                    }
                )
            }
            
            // Medication section
            val totalLogs = uiState.logs.size
            val takenLogs = uiState.logs.count { it.taken }
            val adherencePercent = if (totalLogs > 0) (takenLogs * 100) / totalLogs else 0
            val adherenceText = if (totalLogs > 0) "복약률 ${adherencePercent}%" else "복약률 --%"

            item {
                Text(
                    text = adherenceText,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = Slate900,
                    modifier = Modifier.padding(horizontal = 8.dp)
                )
            }
            
            // Medications
            if (uiState.logs.isEmpty()) {
                item {
                    Text(
                        text = "해당 날짜의 복약 기록이 없습니다.",
                        color = Slate500,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            } else {
                items(uiState.logs) { log ->
                    MedicationCard(log = log)
                }
            }

            item {
                Text(
                    text = "건강 리포트",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = Slate900,
                    modifier = Modifier.padding(horizontal = 8.dp)
                )
            }

            if (uiState.reports.isEmpty()) {
                item {
                    Text(
                        text = "해당 날짜의 건강 리포트가 없습니다.",
                        color = Slate500,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp)
                    )
                }
            } else {
                items(uiState.reports, key = { "report-${it.id}" }) { report ->
                    ArchiveInsightCard(
                        insight = report,
                        matchMedicationCardStyle = true
                    )
                }
            }

            // Glucose
            item {
                Text(
                    text = "혈당",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = Slate900,
                    modifier = Modifier.padding(horizontal = 8.dp)
                )
            }
            if (uiState.glucoseRecords.isEmpty()) {
                item {
                    Text(
                        text = "해당 날짜의 혈당 기록이 없습니다.",
                        color = Slate500,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            } else {
                item {
                    GlucoseRecordsCard(records = uiState.glucoseRecords.sortedBy { it.time })
                }
            }

            // Lifestyle
            item {
                Text(
                    text = "생활습관·정서",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = Slate900,
                    modifier = Modifier.padding(horizontal = 8.dp)
                )
            }
            if (uiState.lifestyleRecords.isEmpty()) {
                item {
                    Text(
                        text = "해당 날짜의 생활습관·정서 기록이 없습니다.",
                        color = Slate500,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            } else {
                items(uiState.lifestyleRecords) { record ->
                    LifestyleCard(record = record)
                }
            }
        }
    }

    if (showMonthYearPicker) {
        MonthYearPickerDialog(
            selectedYear = pickerYear,
            selectedMonth = pickerMonth,
            selectedDay = pickerDay,
            onYearSelected = { pickerYear = it },
            onMonthSelected = { pickerMonth = it },
            onDaySelected = { pickerDay = it },
            onConfirm = {
                val targetTotalMonths = pickerYear * 12 + pickerMonth
                val targetPage = initialPage + (targetTotalMonths - baseTotalMonths)
                val selectedDate = String.format(
                    Locale.US,
                    "%04d-%02d-%02d",
                    pickerYear,
                    pickerMonth + 1,
                    pickerDay
                )
                if (targetPage == pagerState.currentPage) {
                    viewModel.selectDate(selectedDate)
                } else {
                    pendingPickerDate = selectedDate
                    coroutineScope.launch {
                        pagerState.scrollToPage(targetPage)
                    }
                }
                showMonthYearPicker = false
            },
            onDismiss = { showMonthYearPicker = false }
        )
    }
}

@Composable
fun CalendarCard(
    pagerState: androidx.compose.foundation.pager.PagerState,
    baseTotalMonths: Int,
    initialPage: Int,
    selectedDate: String,
    medicationAdherenceByDate: Map<String, Int>,
    onDateSelected: (String) -> Unit,
    onMonthYearClick: () -> Unit,
    onPrevMonth: () -> Unit,
    onNextMonth: () -> Unit
) {
    val currentPage = pagerState.currentPage
    val currentTotalMonths = baseTotalMonths + (currentPage - initialPage)
    val currentYear = currentTotalMonths / 12
    val currentMonth = currentTotalMonths % 12
    val currentMonthRows = remember(currentYear, currentMonth) {
        monthRowCount(currentYear, currentMonth)
    }
    
    val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())
    val selectedDateLabel = remember(selectedDate, currentYear, currentMonth) {
        runCatching {
            val parsed = sdf.parse(selectedDate)
            SimpleDateFormat("yyyy년 M월 d일", Locale.KOREA).format(parsed!!)
        }.getOrDefault(String.format(Locale.KOREA, "%d년 %d월 1일", currentYear, currentMonth + 1))
    }
    
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .shadow(
                elevation = 6.dp,
                shape = RoundedCornerShape(18.dp),
                spotColor = AppleBlue.copy(alpha = 0.1f)
            ),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = White),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onPrevMonth) {
                    Icon(Icons.Default.ChevronLeft, contentDescription = "이전 달", tint = Slate700)
                }
                Text(
                    text = selectedDateLabel,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.clickable(onClick = onMonthYearClick)
                )
                IconButton(onClick = onNextMonth) {
                    Icon(Icons.Default.ChevronRight, contentDescription = "다음 달", tint = Slate700)
                }
            }
            
            Spacer(modifier = Modifier.height(16.dp))
            
            // Days of week
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                listOf("일", "월", "화", "수", "목", "금", "토").forEach { day ->
                    Text(
                        text = day,
                        color = if (day == "일") Color(0xFFEF4444) else if (day == "토") Color(0xFF3B82F6) else Slate500,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f),
                        textAlign = TextAlign.Center
                    )
                }
            }
            
            Spacer(modifier = Modifier.height(8.dp))
            
            // Horizontal Pager for gallery-style swiping between calendar months
            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                val rowHeight = (maxWidth / 7) + 8.dp
                val animatedPagerHeight by animateDpAsState(
                    targetValue = rowHeight * currentMonthRows,
                    animationSpec = tween(
                        durationMillis = 320,
                        easing = FastOutSlowInEasing
                    ),
                    label = "calendarMonthHeight"
                )

                HorizontalPager(
                    state = pagerState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(animatedPagerHeight)
                ) { page ->
                    val pageTotalMonths = baseTotalMonths + (page - initialPage)
                    val pageYear = pageTotalMonths / 12
                    val pageMonth = pageTotalMonths % 12

                    MonthGridView(
                        year = pageYear,
                        month = pageMonth,
                        selectedDate = selectedDate,
                        medicationAdherenceByDate = medicationAdherenceByDate,
                        onDateSelected = onDateSelected
                    )
                }
            }
        }
    }
}

private fun monthRowCount(year: Int, month: Int): Int {
    val calendar = Calendar.getInstance().apply {
        set(Calendar.YEAR, year)
        set(Calendar.MONTH, month)
        set(Calendar.DAY_OF_MONTH, 1)
    }
    val leadingDays = calendar.get(Calendar.DAY_OF_WEEK) - 1
    val daysInMonth = calendar.getActualMaximum(Calendar.DAY_OF_MONTH)
    return (leadingDays + daysInMonth + 6) / 7
}

@Composable
fun MonthGridView(
    year: Int,
    month: Int,
    selectedDate: String,
    medicationAdherenceByDate: Map<String, Int>,
    onDateSelected: (String) -> Unit
) {
    val cal = Calendar.getInstance().apply {
        set(Calendar.YEAR, year)
        set(Calendar.MONTH, month)
        set(Calendar.DAY_OF_MONTH, 1)
    }
    
    val firstDayOfWeek = cal.get(Calendar.DAY_OF_WEEK) - 1
    val maxDays = cal.getActualMaximum(Calendar.DAY_OF_MONTH)
    
    val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())
    val daysInMonth = mutableListOf<String?>()
    for (i in 0 until firstDayOfWeek) {
        daysInMonth.add(null)
    }
    for (i in 1..maxDays) {
        cal.set(Calendar.DAY_OF_MONTH, i)
        daysInMonth.add(sdf.format(cal.time))
    }

    val rows = (daysInMonth.size / 7) + if (daysInMonth.size % 7 == 0) 0 else 1
    Column {
        for (r in 0 until rows) {
            Row(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                for (c in 0..6) {
                    val index = r * 7 + c
                    if (index < daysInMonth.size) {
                        val dateStr = daysInMonth[index]
                        if (dateStr == null) {
                            Box(modifier = Modifier.weight(1f))
                        } else {
                            val dayNum = dateStr.takeLast(2).toInt() // fast parse dd
                            val isSelected = dateStr == selectedDate
                            val adherencePercent = medicationAdherenceByDate[dateStr]
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .aspectRatio(1f)
                                    .padding(2.dp)
                                    .clickable { onDateSelected(dateStr) },
                                contentAlignment = Alignment.Center
                            ) {
                                if (adherencePercent != null) {
                                    MedicationAdherenceRing(
                                        adherencePercent = adherencePercent,
                                        modifier = Modifier.size(44.dp)
                                    )
                                }
                                if (isSelected) {
                                    Box(
                                        modifier = Modifier
                                            .size(34.dp)
                                            .clip(CircleShape)
                                            .background(AppleBlue)
                                    )
                                }
                                Text(
                                    text = dayNum.toString(),
                                    color = if (isSelected) White else if (c == 0) Color(0xFFEF4444) else if (c == 6) Color(0xFF3B82F6) else Slate900,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                                )
                            }
                        }
                    } else {
                        Box(modifier = Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
private fun MedicationAdherenceRing(
    adherencePercent: Int,
    modifier: Modifier = Modifier
) {
    val progress = adherencePercent.coerceIn(0, 100)
    val ringColor = medicationAdherenceColor(progress)

    Canvas(modifier = modifier) {
        val strokeWidth = 3.dp.toPx()
        val inset = strokeWidth / 2f
        val arcSize = Size(
            width = size.width - strokeWidth,
            height = size.height - strokeWidth
        )
        val stroke = Stroke(width = strokeWidth, cap = StrokeCap.Round)

        drawArc(
            color = ringColor.copy(alpha = 0.18f),
            startAngle = -90f,
            sweepAngle = 360f,
            useCenter = false,
            topLeft = Offset(inset, inset),
            size = arcSize,
            style = stroke
        )
        if (progress > 0) {
            drawArc(
                color = ringColor,
                startAngle = -90f,
                sweepAngle = 360f * (progress / 100f),
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = arcSize,
                style = stroke
            )
        }
    }
}

private fun medicationAdherenceColor(adherencePercent: Int): Color {
    val progress = adherencePercent.coerceIn(0, 100)
    val hue = when {
        progress <= 30 -> 0f
        progress <= 70 -> ((progress - 30) / 40f) * 30f
        else -> 30f + ((progress - 70) / 30f) * 90f
    }
    return Color(
        android.graphics.Color.HSVToColor(
            floatArrayOf(hue, 0.88f, 0.92f)
        )
    )
}

@Composable
private fun MonthYearPickerDialog(
    selectedYear: Int,
    selectedMonth: Int,
    selectedDay: Int,
    onYearSelected: (Int) -> Unit,
    onMonthSelected: (Int) -> Unit,
    onDaySelected: (Int) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    val years = remember { (2000..2100).toList() }
    val months = remember { (1..12).toList() }
    val maxDay = remember(selectedYear, selectedMonth) {
        Calendar.getInstance().apply {
            set(Calendar.YEAR, selectedYear)
            set(Calendar.MONTH, selectedMonth)
            set(Calendar.DAY_OF_MONTH, 1)
        }.getActualMaximum(Calendar.DAY_OF_MONTH)
    }
    val days = remember(maxDay) { (1..maxDay).toList() }

    LaunchedEffect(maxDay) {
        if (selectedDay > maxDay) onDaySelected(maxDay)
    }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .shadow(16.dp, RoundedCornerShape(28.dp)),
            shape = RoundedCornerShape(28.dp),
            color = White
        ) {
            Column(
                modifier = Modifier.padding(top = 24.dp, bottom = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    DateWheelColumn(
                        values = years,
                        selectedValue = selectedYear,
                        label = { "${it}년" },
                        onValueSelected = onYearSelected,
                        modifier = Modifier.weight(1f)
                    )
                    DateWheelColumn(
                        values = months,
                        selectedValue = selectedMonth + 1,
                        label = { String.format(Locale.KOREA, "%02d월", it) },
                        onValueSelected = { onMonthSelected(it - 1) },
                        modifier = Modifier.weight(1f)
                    )
                    DateWheelColumn(
                        values = days,
                        selectedValue = selectedDay.coerceAtMost(maxDay),
                        label = { String.format(Locale.KOREA, "%02d일", it) },
                        onValueSelected = onDaySelected,
                        modifier = Modifier.weight(1f)
                    )
                }

                Spacer(modifier = Modifier.height(18.dp))

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .padding(horizontal = 28.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(
                        onClick = onDismiss,
                        modifier = Modifier.weight(1f).fillMaxHeight()
                    ) {
                        Text(
                            "취소",
                            style = MaterialTheme.typography.titleMedium,
                            color = Slate900,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    VerticalDivider(
                        modifier = Modifier.height(24.dp),
                        color = Slate100
                    )
                    TextButton(
                        onClick = onConfirm,
                        modifier = Modifier.weight(1f).fillMaxHeight()
                    ) {
                        Text(
                            "완료",
                            style = MaterialTheme.typography.titleMedium,
                            color = Slate900,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DateWheelColumn(
    values: List<Int>,
    selectedValue: Int,
    label: (Int) -> String,
    onValueSelected: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val selectedIndex = values.indexOf(selectedValue).coerceAtLeast(0)
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = selectedIndex)
    val itemHeight = 54.dp
    val centeredIndex by remember {
        derivedStateOf {
            val layoutInfo = listState.layoutInfo
            val viewportCenter = (layoutInfo.viewportStartOffset + layoutInfo.viewportEndOffset) / 2
            layoutInfo.visibleItemsInfo.minByOrNull { item ->
                abs((item.offset + item.size / 2) - viewportCenter)
            }?.index ?: selectedIndex
        }
    }

    LaunchedEffect(selectedIndex) {
        if (!listState.isScrollInProgress) {
            listState.scrollToItem(selectedIndex)
        }
    }

    LaunchedEffect(listState) {
        snapshotFlow { listState.isScrollInProgress }.collect { isScrolling ->
            if (!isScrolling) {
                val layoutInfo = listState.layoutInfo
                val viewportCenter = (layoutInfo.viewportStartOffset + layoutInfo.viewportEndOffset) / 2
                val targetIndex = layoutInfo.visibleItemsInfo.minByOrNull { item ->
                    abs((item.offset + item.size / 2) - viewportCenter)
                }?.index ?: selectedIndex
                if (targetIndex != selectedIndex) {
                    values.getOrNull(targetIndex)?.let(onValueSelected)
                }
                if (listState.firstVisibleItemIndex != targetIndex ||
                    listState.firstVisibleItemScrollOffset != 0
                ) {
                    listState.animateScrollToItem(targetIndex)
                }
            }
        }
    }

    LazyColumn(
        state = listState,
        modifier = modifier.height(itemHeight * 3),
        contentPadding = PaddingValues(vertical = itemHeight),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        items(values.size, key = { values[it] }) { index ->
            val isCentered = index == centeredIndex
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(itemHeight)
                    .clickable {
                        onValueSelected(values[index])
                    },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = label(values[index]),
                    color = if (isCentered) Slate900 else Slate400.copy(alpha = 0.55f),
                    fontSize = if (isCentered) 24.sp else 20.sp,
                    fontWeight = if (isCentered) FontWeight.Bold else FontWeight.Normal,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
fun MedicationCard(log: MedicationLog) {
    val cardBg = if (log.taken) Slate50 else White
    
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .shadow(
                elevation = 6.dp,
                shape = RoundedCornerShape(14.dp),
                spotColor = AppleBlue.copy(alpha = 0.1f)
            )
            .background(cardBg, RoundedCornerShape(14.dp))
            .padding(16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(if (log.taken) AppleBlue else Slate100),
                contentAlignment = Alignment.Center
            ) {
                if (log.taken) {
                    Icon(Icons.Default.CheckCircle, contentDescription = "복용완료", tint = White)
                } else {
                    Text(log.scheduledTime, fontWeight = FontWeight.Bold, color = Slate500, fontSize = 12.sp)
                }
            }
            Spacer(modifier = Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(log.medicationName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = Slate900)
                if (log.memo?.isNotBlank() == true) {
                    Text(log.memo, style = MaterialTheme.typography.bodySmall, color = Slate500)
                }
            }
        }
    }
}

@Composable
fun GlucoseRecordsCard(records: List<GlucoseRecord>, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .shadow(
                elevation = 6.dp,
                shape = RoundedCornerShape(14.dp),
                spotColor = AppleBlue.copy(alpha = 0.1f)
            )
            .background(White, RoundedCornerShape(14.dp))
    ) {
        Column {
            records.forEachIndexed { index, record ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "${record.time.toHourMinute()} · ${record.measurementType.ifBlank { "혈당" }}",
                        style = MaterialTheme.typography.labelMedium,
                        color = Slate600
                    )
                    Spacer(Modifier.weight(1f))
                    Text(
                        record.glucoseValue.toString(),
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                        color = if (
                            assessType2GlucoseRange(record.glucoseValue, record.measurementType) ==
                            GlucoseRangeAssessment.OUT_OF_RANGE
                        ) AppleRed else Slate900
                    )
                    Text(" mg/dL", style = MaterialTheme.typography.bodyMedium, color = Slate500)
                }
                if (index < records.lastIndex) {
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp), color = Slate100)
                }
            }
        }
    }
}

private fun String.toHourMinute(): String {
    val parts = split(':')
    val hour = parts.getOrNull(0)?.toIntOrNull() ?: return this
    val minute = parts.getOrNull(1)?.take(2)?.toIntOrNull() ?: return this
    return String.format(Locale.US, "%02d:%02d", hour, minute)
}

@Composable
fun LifestyleCard(record: LifestyleRecord, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .shadow(
                elevation = 6.dp,
                shape = RoundedCornerShape(14.dp),
                spotColor = AppleBlue.copy(alpha = 0.1f)
            )
            .background(Color.White, RoundedCornerShape(14.dp))
            .padding(16.dp)
    ) {
        Column {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(1f)) {
                    Text("수면", fontSize = 14.sp, lineHeight = 14.sp, color = Slate500)
                    Text(record.sleepHours?.let { "${it}h" } ?: "--", fontWeight = FontWeight.Bold, fontSize = 18.sp, lineHeight = 18.sp, color = Slate900)
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(1f)) {
                    Text("운동", fontSize = 14.sp, lineHeight = 14.sp, color = Slate500)
                    Text(record.exerciseMinutes?.let { "${it}m" } ?: "--", fontWeight = FontWeight.Bold, fontSize = 18.sp, lineHeight = 18.sp, color = Slate900)
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(1f)) {
                    Text("물", fontSize = 14.sp, lineHeight = 14.sp, color = Slate500)
                    Text(record.waterCups?.let { "${it}컵" } ?: "--", fontWeight = FontWeight.Bold, fontSize = 18.sp, lineHeight = 18.sp, color = Slate900)
                }
            }
            
            HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp), color = Slate100)
            
            Row(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "스트레스: ${record.stressLevel?.let { "$it/5" } ?: "--"}",
                    fontSize = 16.sp,
                    lineHeight = 16.sp,
                    color = Color(0xFFEF4444),
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = "기분: ${record.moodLevel?.let { "$it/5" } ?: "--"}",
                    fontSize = 16.sp,
                    lineHeight = 16.sp,
                    color = Color(0xFF10B981),
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = "피로: ${record.fatigueLevel?.let { "$it/5" } ?: "--"}",
                    fontSize = 16.sp,
                    lineHeight = 16.sp,
                    color = Color(0xFFF59E0B),
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f)
                )
            }
            
            val visibleFreeMemo = record.freeMemo.visibleUserMemo()
            if (record.mealContent.isNotBlank() || record.bodyConditionMemo.isNotBlank() || visibleFreeMemo != null) {
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp), color = Slate100)
            }
            
            if (record.mealContent.isNotBlank()) {
                Text("식사 기록: ${record.mealContent}", fontSize = 14.sp, color = Slate700, modifier = Modifier.padding(top = 4.dp))
            }
            if (record.mealPhotoUri.isNotBlank()) {
                 val uri = android.net.Uri.parse(record.mealPhotoUri)
                 AsyncImage(
                    model = uri,
                    contentDescription = "식사 사진",
                    modifier = Modifier.fillMaxWidth().height(150.dp).padding(top = 8.dp).clip(RoundedCornerShape(8.dp)),
                    contentScale = ContentScale.Crop
                )
            }
            if (record.bodyConditionMemo.isNotBlank()) {
                Text("몸 상태: ${record.bodyConditionMemo}", fontSize = 14.sp, color = Slate700, modifier = Modifier.padding(top = 4.dp))
            }
            visibleFreeMemo?.let { memo ->
                Text("메모: $memo", fontSize = 14.sp, color = Slate700, modifier = Modifier.padding(top = 4.dp))
            }
        }
    }
}
