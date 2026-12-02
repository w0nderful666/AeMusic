package com.aemusic.feature.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.aemusic.core.model.Track
import com.aemusic.provider.ProviderResult
import com.aemusic.provider.netease.NeteaseDiscoveryRepository
import com.aemusic.provider.netease.OnlinePlaylist
import com.aemusic.provider.netease.OnlinePlaylistDetail
import com.aemusic.provider.netease.OnlineToplist
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class HomeDiscoveryUiState(
    val categories: List<String> = emptyList(),
    val selectedCategory: String = "全部",
    val playlists: List<OnlinePlaylist> = emptyList(),
    val isPlaylistsLoading: Boolean = false,
    val toplists: List<OnlineToplist> = emptyList(),
    val isToplistsLoading: Boolean = false,
    val dailyRecommendations: List<Track> = emptyList(),
    val isDailyLoading: Boolean = false,
    val personalFm: List<Track> = emptyList(),
    val isFmLoading: Boolean = false,
    val requestedPlaylistId: String? = null,
    val selectedPlaylistDetail: OnlinePlaylistDetail? = null,
    val isDetailLoading: Boolean = false,
    val detailError: String? = null,
    val isRefreshing: Boolean = false,
)

internal fun beginPlaylistDetailLoad(
    current: HomeDiscoveryUiState,
    playlistId: String,
): HomeDiscoveryUiState {
    val preserveCurrent = current.selectedPlaylistDetail?.id == playlistId
    return current.copy(
        requestedPlaylistId = playlistId,
        selectedPlaylistDetail = if (preserveCurrent) current.selectedPlaylistDetail else null,
        isDetailLoading = true,
        detailError = null,
    )
}

internal fun finishPlaylistDetailLoad(
    current: HomeDiscoveryUiState,
    playlistId: String,
    result: ProviderResult<OnlinePlaylistDetail>,
    failureMessage: String = "加载歌单失败，请检查网络",
): HomeDiscoveryUiState {
    if (current.requestedPlaylistId != playlistId) return current
    return when (result) {
        is ProviderResult.Success -> current.copy(
            selectedPlaylistDetail = result.value,
            isDetailLoading = false,
            detailError = null,
        )
        is ProviderResult.Failure -> current.copy(
            isDetailLoading = false,
            detailError = failureMessage,
        )
    }
}

class HomeViewModel(
    private val discoveryRepository: NeteaseDiscoveryRepository,
) : ViewModel() {
    private var playlistsJob: Job? = null
    private var detailJob: Job? = null
    private var refreshJob: Job? = null

    private val _discoveryState = MutableStateFlow(HomeDiscoveryUiState(categories = discoveryRepository.categories))
    val discoveryState: StateFlow<HomeDiscoveryUiState> = _discoveryState.asStateFlow()

    init {
        loadDailyRecommendations()
        loadToplists()
        loadPlaylists("全部")
    }

    fun selectCategory(category: String) {
        if (_discoveryState.value.selectedCategory == category) return
        _discoveryState.value = _discoveryState.value.copy(selectedCategory = category)
        loadPlaylists(category)
    }

    fun loadPlaylists(category: String) {
        playlistsJob?.cancel()
        playlistsJob = viewModelScope.launch {
            _discoveryState.value = _discoveryState.value.copy(isPlaylistsLoading = true)
            when (val res = discoveryRepository.fetchPlaylists(category = category, limit = 20)) {
                is ProviderResult.Success -> {
                    if (_discoveryState.value.selectedCategory != category) return@launch
                    _discoveryState.value = _discoveryState.value.copy(
                        playlists = res.value,
                        isPlaylistsLoading = false,
                    )
                }
                is ProviderResult.Failure -> {
                    _discoveryState.value = _discoveryState.value.copy(isPlaylistsLoading = false)
                }
            }
        }
    }

    fun loadToplists() {
        viewModelScope.launch {
            _discoveryState.value = _discoveryState.value.copy(isToplistsLoading = true)
            when (val res = discoveryRepository.fetchToplists()) {
                is ProviderResult.Success -> {
                    _discoveryState.value = _discoveryState.value.copy(
                        toplists = res.value,
                        isToplistsLoading = false,
                    )
                }
                is ProviderResult.Failure -> {
                    _discoveryState.value = _discoveryState.value.copy(isToplistsLoading = false)
                }
            }
        }
    }

    fun loadDailyRecommendations() {
        viewModelScope.launch {
            _discoveryState.value = _discoveryState.value.copy(isDailyLoading = true)
            when (val res = discoveryRepository.fetchDailyRecommendations()) {
                is ProviderResult.Success -> {
                    _discoveryState.value = _discoveryState.value.copy(
                        dailyRecommendations = res.value,
                        isDailyLoading = false,
                    )
                }
                is ProviderResult.Failure -> {
                    _discoveryState.value = _discoveryState.value.copy(isDailyLoading = false)
                }
            }
        }
    }

    fun loadPersonalFm(onLoaded: ((List<Track>) -> Unit)? = null) {
        viewModelScope.launch {
            _discoveryState.value = _discoveryState.value.copy(isFmLoading = true)
            when (val res = discoveryRepository.fetchPersonalFm()) {
                is ProviderResult.Success -> {
                    _discoveryState.value = _discoveryState.value.copy(
                        personalFm = res.value,
                        isFmLoading = false,
                    )
                    onLoaded?.invoke(res.value)
                }
                is ProviderResult.Failure -> {
                    _discoveryState.value = _discoveryState.value.copy(isFmLoading = false)
                }
            }
        }
    }

    fun refreshDiscovery() {
        refreshJob?.cancel()
        val category = _discoveryState.value.selectedCategory
        refreshJob = viewModelScope.launch {
            _discoveryState.value = _discoveryState.value.copy(isRefreshing = true)
            try {
                coroutineScope {
                    val dailyDeferred = async { discoveryRepository.fetchDailyRecommendations(forceRefresh = true) }
                    val toplistsDeferred = async { discoveryRepository.fetchToplists(forceRefresh = true) }
                    val playlistsDeferred = async { discoveryRepository.fetchPlaylists(category = category, limit = 20, forceRefresh = true) }
                    val dailyRes = dailyDeferred.await()
                    val toplistsRes = toplistsDeferred.await()
                    val playlistsRes = playlistsDeferred.await()
                    var updated = _discoveryState.value
                    if (dailyRes is ProviderResult.Success) {
                        updated = updated.copy(dailyRecommendations = dailyRes.value)
                    }
                    if (toplistsRes is ProviderResult.Success) {
                        updated = updated.copy(toplists = toplistsRes.value)
                    }
                    if (playlistsRes is ProviderResult.Success && updated.selectedCategory == category) {
                        updated = updated.copy(playlists = playlistsRes.value)
                    }
                    _discoveryState.value = updated
                }
            } finally {
                _discoveryState.value = _discoveryState.value.copy(isRefreshing = false)
            }
        }
    }

    fun openPlaylist(playlistId: String, forceRefresh: Boolean = false) {
        detailJob?.cancel()
        if (!forceRefresh) {
            discoveryRepository.peekPlaylistDetail(playlistId)?.let { cached ->
                _discoveryState.value = _discoveryState.value.copy(
                    requestedPlaylistId = playlistId,
                    selectedPlaylistDetail = cached,
                    isDetailLoading = false,
                    detailError = null,
                )
                return
            }
        }
        _discoveryState.value = beginPlaylistDetailLoad(_discoveryState.value, playlistId)
        detailJob = viewModelScope.launch {
            val res = discoveryRepository.fetchPlaylistDetail(playlistId, forceRefresh)
            _discoveryState.value = finishPlaylistDetailLoad(_discoveryState.value, playlistId, res)
        }
    }

    fun retryPlaylistDetail() {
        val id = _discoveryState.value.requestedPlaylistId ?: _discoveryState.value.selectedPlaylistDetail?.id ?: return
        openPlaylist(id, forceRefresh = true)
    }

    fun closePlaylistDetail() {
        detailJob?.cancel()
        _discoveryState.value = _discoveryState.value.copy(
            requestedPlaylistId = null,
            selectedPlaylistDetail = null,
            isDetailLoading = false,
            detailError = null,
        )
    }

    fun showExternalPlaylist(detail: OnlinePlaylistDetail) {
        detailJob?.cancel()
        _discoveryState.value = _discoveryState.value.copy(
            requestedPlaylistId = detail.id,
            selectedPlaylistDetail = detail,
            isDetailLoading = false,
            detailError = null,
        )
    }

    companion object {
        fun factory(discoveryRepository: NeteaseDiscoveryRepository) = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = HomeViewModel(discoveryRepository) as T
        }
    }
}
