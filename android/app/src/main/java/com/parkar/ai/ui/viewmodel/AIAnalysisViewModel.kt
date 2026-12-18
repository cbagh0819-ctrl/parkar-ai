package com.parkar.ai.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.parkar.ai.config.AIConfiguration
import com.parkar.ai.data.repository.AIAnalysisRepository
import com.parkar.ai.domain.model.AIObservationScene
import com.parkar.ai.domain.model.AISignAnalysis
import com.parkar.ai.domain.model.AvailabilityPrediction
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class AIAnalysisUiState(
    val config: AIConfiguration = AIConfiguration(),
    val isAnalyzing: Boolean = false,
    val lastScene: AIObservationScene? = null,
    val lastSign: AISignAnalysis? = null,
    val prediction: AvailabilityPrediction? = null,
    val lastStatusMsg: String = "",
)

/**
 * ViewModel dedicated to backend-proxied AI Visual Analysis, Sign Recognition,
 * Occupancy Prediction, and Evidence Deletion (`AIAnalysisViewModel.kt`).
 */
class AIAnalysisViewModel(
    private val aiRepo: AIAnalysisRepository = AIAnalysisRepository(),
) : ViewModel() {

    private val _state = MutableStateFlow(AIAnalysisUiState())
    val state: StateFlow<AIAnalysisUiState> = _state.asStateFlow()

    fun refreshCapabilities(baseUrl: String, verifyAuth: Boolean = false) {
        viewModelScope.launch {
            val cfg = withContext(Dispatchers.IO) { aiRepo.fetchCapabilities(baseUrl, verifyAuth) }
            if (cfg != null) {
                _state.update { it.copy(config = cfg) }
            }
        }
    }

    fun analyzeStreetScene(
        baseUrl: String,
        jwtToken: String,
        photoFile: File,
        zoneId: String?,
        consentGiven: Boolean,
    ) {
        _state.update { it.copy(isAnalyzing = true, lastStatusMsg = "Compressing & analyzing scene...") }
        viewModelScope.launch {
            val bearer = if (jwtToken.isNotBlank()) "Bearer $jwtToken" else null
            val (scene, msg) = withContext(Dispatchers.IO) {
                aiRepo.analyzeScene(baseUrl, bearer, photoFile, zoneId, consentGiven)
            }
            _state.update {
                it.copy(
                    isAnalyzing = false,
                    lastScene = scene ?: it.lastScene,
                    lastStatusMsg = msg,
                )
            }
        }
    }

    fun analyzeParkingSign(
        baseUrl: String,
        jwtToken: String,
        photoFile: File,
        zoneId: String?,
        consentGiven: Boolean,
    ) {
        _state.update { it.copy(isAnalyzing = true, lastStatusMsg = "Reading parking sign via Vision...") }
        viewModelScope.launch {
            val bearer = if (jwtToken.isNotBlank()) "Bearer $jwtToken" else null
            val (sign, msg) = withContext(Dispatchers.IO) {
                aiRepo.analyzeSign(baseUrl, bearer, photoFile, zoneId, consentGiven)
            }
            _state.update {
                it.copy(
                    isAnalyzing = false,
                    lastSign = sign ?: it.lastSign,
                    lastStatusMsg = msg,
                )
            }
        }
    }

    fun loadPrediction(baseUrl: String, zoneId: String, arrivalMinutes: Int = 10) {
        viewModelScope.launch {
            val pred = withContext(Dispatchers.IO) { aiRepo.fetchPrediction(baseUrl, zoneId, arrivalMinutes) }
            _state.update {
                it.copy(
                    prediction = pred,
                    lastStatusMsg = if (pred != null) "Loaded ${pred.status} occupancy estimate." else "Prediction unavailable offline.",
                )
            }
        }
    }

    fun deleteObservationEvidence(baseUrl: String, jwtToken: String, obsId: String, isScene: Boolean) {
        viewModelScope.launch {
            val bearer = if (jwtToken.isNotBlank()) "Bearer $jwtToken" else null
            val ok = withContext(Dispatchers.IO) { aiRepo.deleteObservation(baseUrl, bearer, obsId) }
            _state.update {
                it.copy(
                    lastScene = if (ok && isScene && it.lastScene?.observationId == obsId) null else it.lastScene,
                    lastSign = if (ok && !isScene && it.lastSign?.observationId == obsId) null else it.lastSign,
                    lastStatusMsg = if (ok) "Deleted photo observation from backend storage." else "Unable to delete observation.",
                )
            }
        }
    }
}
