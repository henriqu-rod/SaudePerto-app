package com.example.ui.auth

import android.app.Activity
import android.content.Context
import android.util.Log
import androidx.credentials.CredentialManager
import androidx.credentials.GetCredentialRequest
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.SaudeRepository
import com.example.data.User
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.firebase.Timestamp
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.auth
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuthException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

sealed class AuthUiState {
    object Idle : AuthUiState()
    object Loading : AuthUiState()
    data class Success(val user: com.google.firebase.auth.FirebaseUser) : AuthUiState()
    data class Error(val message: String) : AuthUiState()
}

class AuthViewModel : ViewModel() {
    private val auth = Firebase.auth

    private val _uiState = MutableStateFlow<AuthUiState>(AuthUiState.Idle)
    val uiState: StateFlow<AuthUiState> = _uiState.asStateFlow()

    private val _isRegistering = MutableStateFlow(false)
    val isRegistering: StateFlow<Boolean> = _isRegistering.asStateFlow()

    private val _selectedRole = MutableStateFlow("patient") // "patient" or "establishment"
    val selectedRole: StateFlow<String> = _selectedRole.asStateFlow()

    fun toggleMode(registering: Boolean) {
        _isRegistering.value = registering
        if (_uiState.value is AuthUiState.Error) {
            _uiState.value = AuthUiState.Idle
        }
    }

    fun setRole(role: String) {
        _selectedRole.value = role
    }

    private fun translateAuthError(e: Exception): String {
        val code = (e as? FirebaseAuthException)?.errorCode
        return when (code) {
            "ERROR_INVALID_EMAIL" -> "O formato do e-mail informado é inválido."
            "ERROR_WRONG_PASSWORD", "ERROR_INVALID_CREDENTIAL" -> "E-mail ou senha incorretos. Verifique seus dados."
            "ERROR_USER_NOT_FOUND" -> "Nenhuma conta encontrada com este e-mail."
            "ERROR_USER_DISABLED" -> "Esta conta foi desativada."
            "ERROR_TOO_MANY_REQUESTS" -> "Muitas tentativas. Aguarde alguns instantes e tente novamente."
            "ERROR_EMAIL_ALREADY_IN_USE" -> "Este e-mail já está cadastrado em outra conta."
            "ERROR_WEAK_PASSWORD" -> "A senha é muito fraca. Utilize pelo menos 6 caracteres."
            "ERROR_NETWORK_REQUEST_FAILED" -> "Sem conexão com a internet. Verifique sua rede."
            else -> {
                val msg = e.localizedMessage ?: ""
                when {
                    msg.contains("badly formatted", ignoreCase = true) -> "O formato do e-mail informado é inválido."
                    msg.contains("supplied auth credential is incorrect", ignoreCase = true) ||
                        msg.contains("password is invalid", ignoreCase = true) -> "E-mail ou senha incorretos."
                    msg.contains("already in use", ignoreCase = true) -> "Este e-mail já está cadastrado."
                    msg.contains("network error", ignoreCase = true) -> "Erro de conexão com a internet."
                    msg.contains("empty", ignoreCase = true) -> "Preencha o e-mail e a senha para continuar."
                    else -> "Não foi possível concluir a autenticação. Tente novamente."
                }
            }
        }
    }

    fun signInWithEmail(context: Context, email: String, pass: String, name: String, role: String, repository: SaudeRepository) {
        val trimmedEmail = email.trim()
        if (trimmedEmail.isBlank() || pass.isBlank()) {
            _uiState.value = AuthUiState.Error("Informe o e-mail e a senha.")
            return
        }
        viewModelScope.launch {
            _uiState.value = AuthUiState.Loading
            try {
                if (_isRegistering.value) {
                    val result = auth.createUserWithEmailAndPassword(trimmedEmail, pass).await()
                    val firebaseUser = result.user
                    if (firebaseUser != null) {
                        val newUser = User(
                            userId = firebaseUser.uid,
                            name = name.ifBlank { "Usuário SaúdePerto" },
                            email = trimmedEmail,
                            role = role,
                            createdAt = Timestamp.now()
                        )
                        repository.saveUser(newUser)
                        _uiState.value = AuthUiState.Success(firebaseUser)
                    } else {
                        _uiState.value = AuthUiState.Error("Falha ao criar usuário.")
                    }
                } else {
                    val result = auth.signInWithEmailAndPassword(trimmedEmail, pass).await()
                    val firebaseUser = result.user
                    if (firebaseUser != null) {
                        val existing = repository.getUser(firebaseUser.uid)
                        if (existing == null) {
                            repository.saveUser(User(userId = firebaseUser.uid, email = trimmedEmail, name = trimmedEmail.substringBefore("@"), role = role))
                        }
                        _uiState.value = AuthUiState.Success(firebaseUser)
                    } else {
                        _uiState.value = AuthUiState.Error("Falha no login.")
                    }
                }
            } catch (e: Exception) {
                _uiState.value = AuthUiState.Error(translateAuthError(e))
            }
        }
    }

    fun signInWithGoogle(activity: Activity, webClientId: String, repository: SaudeRepository) {
        viewModelScope.launch {
            _uiState.value = AuthUiState.Loading
            try {
                val credentialManager = CredentialManager.create(activity)
                val googleIdOption = GetGoogleIdOption.Builder()
                    .setFilterByAuthorizedAccounts(false)
                    .setServerClientId(webClientId)
                    .setAutoSelectEnabled(false)
                    .build()

                val request = GetCredentialRequest.Builder()
                    .addCredentialOption(googleIdOption)
                    .build()

                val result = credentialManager.getCredential(activity, request)
                val credential = result.credential

                val googleIdTokenCredential = GoogleIdTokenCredential.createFrom(credential.data)
                val googleCredential = GoogleAuthProvider.getCredential(googleIdTokenCredential.idToken, null)

                val authResult = auth.signInWithCredential(googleCredential).await()
                val firebaseUser = authResult.user
                if (firebaseUser != null) {
                    val existing = repository.getUser(firebaseUser.uid)
                    if (existing == null) {
                        repository.saveUser(
                            User(
                                userId = firebaseUser.uid,
                                name = firebaseUser.displayName ?: "Usuário Google",
                                email = firebaseUser.email ?: "",
                                role = _selectedRole.value,
                                createdAt = Timestamp.now()
                            )
                        )
                    }
                    _uiState.value = AuthUiState.Success(firebaseUser)
                } else {
                    _uiState.value = AuthUiState.Error("Falha na autenticação com o Google.")
                }
            } catch (e: Exception) {
                Log.w("AuthViewModel", "Google sign in error", e)
                _uiState.value = AuthUiState.Error("Não foi possível entrar com o Google. Tente novamente.")
            }
        }
    }

    fun recoverPassword(email: String, onComplete: (Boolean, String) -> Unit) {
        val trimmed = email.trim()
        if (trimmed.isBlank()) {
            onComplete(false, "Informe seu e-mail para recuperação.")
            return
        }
        viewModelScope.launch {
            try {
                auth.sendPasswordResetEmail(trimmed).await()
                onComplete(true, "E-mail de recuperação enviado com sucesso!")
            } catch (e: Exception) {
                onComplete(false, translateAuthError(e))
            }
        }
    }
}
