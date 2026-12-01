package com.kernixdev.conest.ui.update

import android.content.Context
import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.kernixdev.conest.BuildConfig
import com.kernixdev.conest.R
import com.kernixdev.conest.core.AppGraph
import com.kernixdev.conest.core.i18n.AppPrefs
import com.kernixdev.conest.core.net.ApiResult
import com.kernixdev.conest.data.repository.AppUpdateInfo
import com.kernixdev.conest.data.repository.AppUpdateRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * 更新检查的界面状态。
 *
 * `noticeRes` 是「设置页里那一行提示」用的**资源 id**（而不是拼好的字符串）：
 * 语言在运行期可切换，字符串必须等到渲染时才按当前语言解析。
 */
data class UpdateUiState(
    val checking: Boolean = false,
    val info: AppUpdateInfo? = null,
    /** 网络/业务失败的原文（服务端中文提示，直接展示）。 */
    val error: String? = null,
    @param:StringRes val noticeRes: Int? = null,
    val noticeArg: String? = null,
    /** 用户点过「稍后」：非强制更新时不再自动弹。 */
    val dismissed: Boolean = false,
) {
    /** 是否有比当前更新的版本。 */
    fun hasUpdate(currentVersionCode: Int): Boolean {
        val latest = info ?: return false
        return latest.enabled && latest.isNewerThan(currentVersionCode)
    }

    /** 是否强制更新（发布时勾了强制，或低于服务端给的最低版本）。 */
    fun forced(currentVersionCode: Int): Boolean {
        val latest = info ?: return false
        return latest.enabled && latest.isNewerThan(currentVersionCode) && latest.forcesUpdate(currentVersionCode)
    }

    /** 弹窗该不该出现：有新版本，且（强制 or 用户还没点「稍后」）。 */
    fun dialogVisible(currentVersionCode: Int): Boolean =
        hasUpdate(currentVersionCode) && (forced(currentVersionCode) || !dismissed)
}

/**
 * 检查更新（P18）。
 *
 * 调用点有三处：进主界面时自动查一次（`AppPrefs.autoCheckUpdate`）、设置页「检查更新」、
 * 主页「关于」卡片。自动检查失败**不打扰用户**（只在设置页里留一行提示）。
 */
class UpdateViewModel(
    private val repository: AppUpdateRepository,
    private val context: Context,
) : ViewModel() {

    private val _state = MutableStateFlow(UpdateUiState())
    val state: StateFlow<UpdateUiState> = _state.asStateFlow()

    /** 当前安装的版本（`BuildConfig` 注入，和 `app/build.gradle.kts` 的 versionCode 同源）。 */
    val currentVersionCode: Int get() = BuildConfig.VERSION_CODE

    val currentVersionName: String get() = BuildConfig.VERSION_NAME

    /**
     * @param manual 用户手动点的（失败/无更新要在设置页给一行提示；自动检查保持安静）
     */
    fun check(manual: Boolean = false) {
        if (_state.value.checking) return
        viewModelScope.launch {
            _state.update {
                it.copy(checking = true, error = null, noticeRes = null, noticeArg = null)
            }
            val channel = AppPrefs.updateChannel(context)
            val result = repository.check(
                channel = channel,
                currentVersionCode = currentVersionCode,
                language = AppPrefs.language(context),
            )
            when (result) {
                is ApiResult.Success -> {
                    val info = result.data
                    val newer = info.enabled && info.isNewerThan(currentVersionCode)
                    _state.update {
                        it.copy(
                            checking = false,
                            info = info,
                            error = null,
                            // 手动点的时候必须给个回执：没新版就说「已是最新版本」
                            noticeRes = if (manual && !newer) R.string.settings_up_to_date else null,
                            noticeArg = null,
                            dismissed = false,
                        )
                    }
                }

                is ApiResult.Failure -> _state.update {
                    it.copy(
                        checking = false,
                        error = result.error.message,
                        noticeRes = if (manual) R.string.settings_update_failed else null,
                        noticeArg = result.error.message,
                    )
                }
            }
        }
    }

    /** 「稍后」：本次会话不再自动弹（强制更新除外，界面层不显示这个按钮）。 */
    fun dismiss() = _state.update { it.copy(dismissed = true) }

    fun clearNotice() = _state.update { it.copy(noticeRes = null, noticeArg = null, error = null) }

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer { UpdateViewModel(AppGraph.appUpdateRepository, AppGraph.appContext) }
        }
    }
}
