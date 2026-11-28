package com.kernixdev.conest.ui.school

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kernixdev.conest.R
import com.kernixdev.conest.core.AppGraph
import com.kernixdev.conest.data.model.School
import com.kernixdev.conest.data.model.SchoolType
import com.kernixdev.conest.ui.common.AlphabetIndexBar
import com.kernixdev.conest.ui.common.Pill
import com.kernixdev.conest.ui.common.StatusEmptyCard
import com.kernixdev.conest.ui.common.StatusErrorCard
import com.kernixdev.conest.ui.common.StatusHintCard
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTopAppBar
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Back
import top.yukonga.miuix.kmp.icon.extended.Search
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** 名单里的一行：分组标题或学校。 */
private sealed interface SchoolRow {
    data class Header(val letter: String) : SchoolRow
    data class Item(val school: School) : SchoolRow
}

/**
 * 选校列表（P3.5）：搜索 + 首字母分组 + 右侧索引条。
 *
 * 名单来自离线 assets（中学 25 862 / 高校 3 308），加载后在内存里过滤，
 * 输入即筛，不触发网络请求。
 */
@Suppress("DEPRECATION")
@Composable
fun SchoolListScreen(
    type: SchoolType,
    selectedName: String?,
    onPick: (School) -> Unit,
    onBack: () -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    var schools by remember { mutableStateOf<List<School>?>(null) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var reloadKey by remember { mutableStateOf(0) }
    val meta by AppGraph.schoolRepository.meta.collectAsStateWithLifecycle()

    LaunchedEffect(type, reloadKey) {
        // 先尝试与服务端比对版本（离线/失败则静默，继续用本地名单）
        loadError = null
        schools = null
        AppGraph.schoolRepository.syncIfNeeded()
        AppGraph.schoolRepository.load(type)
            .onSuccess { schools = it }
            .onFailure { loadError = it.message ?: "名单加载失败" }
    }

    val filtered = remember(schools, query) { filterSchools(schools.orEmpty(), query) }
    val rows = remember(filtered) { buildRows(filtered) }
    val letters = remember(rows) { rows.filterIsInstance<SchoolRow.Header>().map { it.letter } }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()

    Scaffold(
        topBar = {
            SmallTopAppBar(
                title = stringResource(
                    if (type == SchoolType.Middle) R.string.school_picker_middle
                    else R.string.school_picker_university,
                ),
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = MiuixIcons.Back,
                            contentDescription = stringResource(R.string.action_back),
                        )
                    }
                },
            )
        },
        content = { paddingValues ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = paddingValues.calculateTopPadding()),
            ) {
                TextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    label = stringResource(R.string.school_search_hint),
                    useLabelAsPlaceholder = true,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    leadingIcon = {
                        Icon(
                            imageVector = MiuixIcons.Search,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                            tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                    },
                )

                val count = if (type == SchoolType.Middle) meta.middleCount else meta.universityCount
                if (count > 0) {
                    Text(
                        text = if (meta.fromServer) {
                            stringResource(R.string.school_source_server, meta.version, count)
                        } else {
                            stringResource(R.string.school_source_builtin, count)
                        },
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp),
                        style = MiuixTheme.textStyles.footnote2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }

                Box(modifier = Modifier.fillMaxSize()) {
                    when {
                        loadError != null -> Box(modifier = Modifier.padding(20.dp)) {
                            StatusErrorCard(
                                message = stringResource(R.string.school_load_failed, loadError.orEmpty()),
                                onRetry = { reloadKey += 1 },
                            )
                        }

                        schools == null -> Box(modifier = Modifier.padding(20.dp)) {
                            StatusHintCard(text = stringResource(R.string.school_loading))
                        }

                        filtered.isEmpty() -> Box(modifier = Modifier.padding(20.dp)) {
                            StatusEmptyCard(title = stringResource(R.string.school_empty))
                        }

                        else -> LazyColumn(
                            state = listState,
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(end = 30.dp),
                        ) {
                            items(rows.size) { index ->
                                when (val row = rows[index]) {
                                    is SchoolRow.Header -> Text(
                                        text = row.letter,
                                        style = MiuixTheme.textStyles.subtitle,
                                        color = MiuixTheme.colorScheme.primary,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .background(MiuixTheme.colorScheme.background)
                                            .padding(horizontal = 20.dp, vertical = 8.dp),
                                    )

                                    is SchoolRow.Item -> SchoolItem(
                                        school = row.school,
                                        selected = row.school.name == selectedName,
                                        onClick = { onPick(row.school) },
                                    )
                                }
                            }
                        }
                    }

                    if (letters.isNotEmpty() && filtered.isNotEmpty() && loadError == null) {
                        AlphabetIndexBar(
                            letters = letters,
                            onSelect = { letter ->
                                val target = rows.indexOfFirst { it is SchoolRow.Header && it.letter == letter }
                                if (target >= 0) {
                                    scope.launch { listState.scrollToItem(target) }
                                }
                            },
                            modifier = Modifier
                                .align(Alignment.CenterEnd)
                                .fillMaxHeight(0.62f)
                                .padding(end = 4.dp),
                        )
                    }
                }
            }
        },
    )
}

@Composable
private fun SchoolItem(school: School, selected: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 11.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(
                text = school.name,
                style = MiuixTheme.textStyles.body1,
                color = if (selected) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val location = listOf(school.province, school.city)
                .filter { it.isNotBlank() }
                .distinct()
                .joinToString(" ")
            if (location.isNotBlank()) {
                Text(
                    text = location,
                    style = MiuixTheme.textStyles.footnote2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }
        }
        if (selected) {
            Pill(
                text = stringResource(R.string.school_selected),
                containerColor = MiuixTheme.colorScheme.primaryContainer,
                contentColor = MiuixTheme.colorScheme.onPrimaryContainer,
            )
        }
    }
}

/** 名称 / 省 / 市 都参与匹配，忽略大小写。 */
private fun filterSchools(schools: List<School>, query: String): List<School> {
    val q = query.trim()
    if (q.isEmpty()) return schools
    return schools.filter { school ->
        school.name.contains(q, ignoreCase = true) ||
            school.province.contains(q) ||
            school.city.contains(q)
    }
}

/** 按首字母插入分组标题（数据已按 initial + 拼音排序）。 */
private fun buildRows(schools: List<School>): List<SchoolRow> {
    val rows = ArrayList<SchoolRow>(schools.size + 32)
    var current = ""
    schools.forEach { school ->
        val letter = school.initial.ifBlank { "#" }
        if (letter != current) {
            current = letter
            rows += SchoolRow.Header(letter)
        }
        rows += SchoolRow.Item(school)
    }
    return rows
}
