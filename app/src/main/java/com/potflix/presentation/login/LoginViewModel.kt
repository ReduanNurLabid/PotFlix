package com.potflix.presentation.login

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.potflix.data.remote.FirebaseSyncManager
import com.potflix.util.GoogleSignInHelper
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Google sign-in only. Email/password was retired (throwaway temp-mail sign-ups); existing
 * email users are linked to Google, keeping their account and synced data.
 */
@HiltViewModel
class LoginViewModel @Inject constructor(
    private val firebaseSyncManager: FirebaseSyncManager,
    private val cloudRestore: com.potflix.data.repository.CloudRestore
) : ViewModel() {

    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage

    private val _isLoginSuccess = MutableStateFlow(false)
    val isLoginSuccess: StateFlow<Boolean> = _isLoginSuccess

    /** [activityContext] must be an Activity: the Google account sheet is shown over it. */
    fun signInWithGoogle(activityContext: Context) {
        viewModelScope.launch {
            _isLoading.value = true
            _errorMessage.value = null
            val token = GoogleSignInHelper.getIdToken(activityContext)
            token.onSuccess { idToken ->
                firebaseSyncManager.signInWithGoogle(idToken)
                    .onSuccess {
                        try { cloudRestore.restore() } catch (e: Exception) { /* not fatal */ }
                        _isLoginSuccess.value = true
                    }
                    .onFailure { _errorMessage.value = it.localizedMessage ?: "Google sign-in failed." }
            }.onFailure {
                if (it !is GoogleSignInHelper.CancelledException) {
                    _errorMessage.value = it.localizedMessage ?: "Google sign-in failed."
                }
            }
            _isLoading.value = false
        }
    }

    fun loginAsGuest(onSuccess: () -> Unit) {
        viewModelScope.launch {
            _isLoading.value = true
            firebaseSyncManager.loginAsGuest()
            _isLoading.value = false
            onSuccess()
        }
    }

    fun clearError() {
        _errorMessage.value = null
    }
}
