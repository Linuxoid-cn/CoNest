package com.kernixdev.conest.ui.repayment

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.kernixdev.conest.R
import com.kernixdev.conest.core.net.dto.RepaymentOverviewDto

/**
 * 还款卡 / 还款页共用的副标题：只列**非零**的分组，避免「0 笔待还 · 0 笔等你确认」这种噪音。
 *
 * 三块都空时给一句「没有待还的账」——比「全部还清」更像一句人话（审核类的待办也可能为空）。
 */
@Composable
fun repaymentHint(overview: RepaymentOverviewDto): String {
    val parts = buildList {
        if (overview.toPayCount > 0) add(stringResource(R.string.repayment_hint_to_pay, overview.toPayCount))
        if (overview.toReviewCount > 0) {
            add(stringResource(R.string.repayment_hint_review, overview.toReviewCount))
        }
        if (overview.waitingCount > 0) {
            add(stringResource(R.string.repayment_hint_waiting, overview.waitingCount))
        }
    }
    return if (parts.isEmpty()) {
        stringResource(R.string.repayment_hint_clear)
    } else {
        parts.joinToString(" · ")
    }
}
