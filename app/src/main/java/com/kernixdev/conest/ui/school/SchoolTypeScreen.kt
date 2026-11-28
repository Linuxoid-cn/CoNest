package com.kernixdev.conest.ui.school

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.kernixdev.conest.R
import com.kernixdev.conest.data.model.SchoolType
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTopAppBar
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton

/** 选校第一步：先定中学还是大学（两类由不同的离线名单支撑）。 */
@Composable
fun SchoolTypeScreen(
    onPick: (SchoolType) -> Unit,
    onBack: () -> Unit,
) {
    Scaffold(
        topBar = { SmallTopAppBar(title = stringResource(R.string.school_type_title)) },
        content = { paddingValues ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = paddingValues.calculateTopPadding())
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                TypeCard(
                    title = stringResource(R.string.school_type_middle),
                    subtitle = stringResource(R.string.school_type_middle_desc),
                    onClick = { onPick(SchoolType.Middle) },
                )
                TypeCard(
                    title = stringResource(R.string.school_type_university),
                    subtitle = stringResource(R.string.school_type_university_desc),
                    onClick = { onPick(SchoolType.University) },
                )
                TextButton(
                    text = stringResource(R.string.school_back),
                    onClick = onBack,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
    )
}

@Composable
private fun TypeCard(title: String, subtitle: String, onClick: () -> Unit) {
    Card {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(text = title)
            Text(text = subtitle)
        }
    }
}
