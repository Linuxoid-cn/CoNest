package com.kernixdev.conest.ui.profile

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.kernixdev.conest.core.AppGraph
import com.kernixdev.conest.core.net.ApiResult
import com.kernixdev.conest.core.net.dto.AvatarPresetDto
import com.kernixdev.conest.core.validation.AuthValidation
import com.kernixdev.conest.data.local.AvatarStore
import com.kernixdev.conest.data.repository.AuthRepository
import com.kernixdev.conest.data.repository.FileRepository
import com.kernixdev.conest.data.repository.MeRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** 「我的」页的交互状态（用户资料本身来自全局会话，不在这里重复存）。 */
data class ProfileUiState(
    val editingNickname: Boolean = false,
    val nicknameDraft: String = "",
    val savingNickname: Boolean = false,
    val uploadingAvatar: Boolean = false,
    val savingSchool: Boolean = false,
    /** 预设头像列表（`GET /avatars/presets`，服务端渲染的 PNG）。 */
    val presets: List<AvatarPresetDto> = emptyList(),
    val presetsLoading: Boolean = false,
    val pickingPreset: Boolean = false,
    /** P15：收款码上传中。 */
    val uploadingPayQr: Boolean = false,
    val error: String? = null,
    val message: String? = null,
)

/**
 * 资料页 ViewModel：改昵称、换头像。
 *
 * 保存成功后调 [AuthRepository.updateUser] 同步全局会话，
 * 主界面 / 首页自检卡会立刻用上新资料，不需要重新拉接口。
 */
class ProfileViewModel(
    private val meRepository: MeRepository,
    private val authRepository: AuthRepository,
    private val avatarStore: AvatarStore,
    private val files: FileRepository,
) : ViewModel() {

    private val _ui = MutableStateFlow(ProfileUiState())
    val ui: StateFlow<ProfileUiState> = _ui.asStateFlow()

    // ------------------------------------------------------------------ 昵称

    fun startEditNickname(current: String) = _ui.update {
        it.copy(editingNickname = true, nicknameDraft = current, error = null, message = null)
    }

    fun onNicknameDraftChange(value: String) = _ui.update {
        it.copy(nicknameDraft = value.take(NICKNAME_MAX), error = null)
    }

    fun cancelEditNickname() = _ui.update {
        it.copy(editingNickname = false, savingNickname = false, error = null)
    }

    fun saveNickname() {
        if (_ui.value.savingNickname) return
        val draft = _ui.value.nicknameDraft.trim()
        AuthValidation.nicknameError(draft)?.let { message ->
            _ui.update { it.copy(error = message) }
            return
        }
        viewModelScope.launch {
            _ui.update { it.copy(savingNickname = true, error = null) }
            when (val result = meRepository.updateProfile(nickname = draft)) {
                is ApiResult.Success -> {
                    authRepository.updateUser(result.data)
                    _ui.update {
                        it.copy(
                            savingNickname = false,
                            editingNickname = false,
                            message = NICKNAME_UPDATED,
                        )
                    }
                }

                is ApiResult.Failure -> _ui.update {
                    it.copy(savingNickname = false, error = result.error.message)
                }
            }
        }
    }

    // ------------------------------------------------------------------ 头像

    /**
     * 相册选图换头像（P15 起走**真实直传**）。
     *
     * 流程：读字节 → `POST /files/upload-ticket`（purpose=avatar）→ `PUT /files/{id}` →
     * `PATCH /me {avatarUrl: 带签名的相对路径}`。换设备登录也能看到同一张头像，
     * 不再依赖本机 `filesDir`。
     */
    fun onAvatarPicked(uri: Uri) {
        if (_ui.value.uploadingAvatar) return
        viewModelScope.launch {
            _ui.update { it.copy(uploadingAvatar = true, error = null, message = null) }

            val bytes = avatarStore.readBytes(uri)
            if (bytes == null || bytes.isEmpty()) {
                _ui.update { it.copy(uploadingAvatar = false, error = "图片读取失败，请重新选择") }
                return@launch
            }
            val name = avatarStore.displayNameOf(uri)
            val uploaded = files.upload(bytes, name, FileRepository.mimeOf(name, "image/jpeg"), purpose = "avatar")
            val fileUrl = (uploaded as? ApiResult.Success)?.data?.fileUrl
            if (fileUrl.isNullOrBlank()) {
                val message = (uploaded as? ApiResult.Failure)?.error?.message ?: "上传失败，请稍后重试"
                _ui.update { it.copy(uploadingAvatar = false, error = message) }
                return@launch
            }

            when (val result = meRepository.updateProfile(avatarUrl = fileUrl)) {
                is ApiResult.Success -> {
                    authRepository.updateUser(result.data)
                    _ui.update { it.copy(uploadingAvatar = false, message = AVATAR_UPDATED) }
                }

                is ApiResult.Failure -> _ui.update {
                    it.copy(uploadingAvatar = false, error = result.error.message)
                }
            }
        }
    }

    // ------------------------------------------------------------ P15：我的收款码

    /** 上传一张收款码图片（相册里的图片格式都行，≤5 MB）并挂到资料上。 */
    fun uploadPayQr(uri: Uri) {
        if (_ui.value.uploadingPayQr) return
        viewModelScope.launch {
            _ui.update { it.copy(uploadingPayQr = true, error = null, message = null) }
            val bytes = avatarStore.readBytes(uri)
            if (bytes == null || bytes.isEmpty()) {
                _ui.update { it.copy(uploadingPayQr = false, error = "图片读取失败，请重新选择") }
                return@launch
            }
            val name = avatarStore.displayNameOf(uri)
            when (
                val uploaded = files.upload(bytes, name, FileRepository.mimeOf(name, "image/png"), purpose = "pay_qr")
            ) {
                is ApiResult.Success -> {
                    when (val result = meRepository.setPayQr(uploaded.data.fileId)) {
                        is ApiResult.Success -> {
                            authRepository.updateUser(result.data)
                            _ui.update { it.copy(uploadingPayQr = false, message = "收款码已更新") }
                        }

                        is ApiResult.Failure -> _ui.update {
                            it.copy(uploadingPayQr = false, error = result.error.message)
                        }
                    }
                }

                is ApiResult.Failure -> _ui.update {
                    it.copy(uploadingPayQr = false, error = uploaded.error.message)
                }
            }
        }
    }

    /** 清除我的收款码。 */
    fun clearPayQr() {
        if (_ui.value.uploadingPayQr) return
        viewModelScope.launch {
            _ui.update { it.copy(uploadingPayQr = true, error = null) }
            when (val result = meRepository.setPayQr("")) {
                is ApiResult.Success -> {
                    authRepository.updateUser(result.data)
                    _ui.update { it.copy(uploadingPayQr = false, message = "收款码已清除") }
                }

                is ApiResult.Failure -> _ui.update {
                    it.copy(uploadingPayQr = false, error = result.error.message)
                }
            }
        }
    }

    /** 本地 `file://` 头像 → 可解码的绝对路径；网络地址返回 null（P2 不加载网络图）。 */
    fun localPathOf(avatarUrl: String?): String? = avatarStore.localPathOf(avatarUrl)

    // ------------------------------------------------------------ 预设头像（预留接口）

    /**
     * 拉一次预设头像（`GET /avatars/presets`）。
     *
     * 这是 P2 就打通、但界面一直没用的接口；现在作为「换头像」的第二入口：
     * 不想从相册选图时，直接挑一个内置头像（网络 URL，由 Coil 加载）。
     */
    fun loadPresets() {
        if (_ui.value.presetsLoading || _ui.value.presets.isNotEmpty()) return
        viewModelScope.launch {
            _ui.update { it.copy(presetsLoading = true, error = null) }
            when (val result = meRepository.avatarPresets()) {
                is ApiResult.Success -> _ui.update {
                    it.copy(presetsLoading = false, presets = result.data)
                }

                is ApiResult.Failure -> _ui.update {
                    it.copy(presetsLoading = false, error = result.error.message)
                }
            }
        }
    }

    /** 选中一个预设头像：直接 `PATCH /me` 回填 URL，并同步全局会话。 */
    fun choosePreset(url: String) {
        if (_ui.value.pickingPreset || url.isBlank()) return
        viewModelScope.launch {
            _ui.update { it.copy(pickingPreset = true, error = null, message = null) }
            when (val result = meRepository.updateProfile(avatarUrl = url)) {
                is ApiResult.Success -> {
                    authRepository.updateUser(result.data)
                    _ui.update {
                        it.copy(pickingPreset = false, message = AVATAR_UPDATED)
                    }
                }

                is ApiResult.Failure -> _ui.update {
                    it.copy(pickingPreset = false, error = result.error.message)
                }
            }
        }
    }

    /** 选校页选完学校后保存到 `PATCH /me`。 */
    fun setSchool(school: String, onSaved: () -> Unit) {
        if (_ui.value.savingSchool) return
        viewModelScope.launch {
            _ui.update { it.copy(savingSchool = true, error = null, message = null) }
            when (val result = meRepository.updateProfile(school = school.trim())) {
                is ApiResult.Success -> {
                    authRepository.updateUser(result.data)
                    _ui.update { it.copy(savingSchool = false, message = SCHOOL_UPDATED) }
                    onSaved()
                }

                is ApiResult.Failure -> _ui.update {
                    it.copy(savingSchool = false, error = result.error.message)
                }
            }
        }
    }

    fun consumeMessage() = _ui.update { it.copy(message = null, error = null) }

    companion object {
        private const val NICKNAME_MAX = 20
        private const val NICKNAME_UPDATED = "昵称已更新"
        private const val AVATAR_UPDATED = "头像已更新"
        private const val SCHOOL_UPDATED = "学校已更新"

        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                ProfileViewModel(
                    meRepository = AppGraph.meRepository,
                    authRepository = AppGraph.authRepository,
                    avatarStore = AppGraph.avatarStore,
                    files = AppGraph.fileRepository,
                )
            }
        }
    }
}
