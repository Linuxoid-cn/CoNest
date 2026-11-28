package com.kernixdev.conest.ui.home

import com.kernixdev.conest.core.net.dto.MeDto

/** 主页状态：P0 阶段只有「接口层自检」这一件事。 */
sealed interface HomeUiState {

    data object Loading : HomeUiState

    data class Ready(val me: MeDto) : HomeUiState

    data class Failed(val message: String) : HomeUiState
}
