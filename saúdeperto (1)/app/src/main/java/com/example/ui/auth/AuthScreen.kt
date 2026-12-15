package com.example.ui.auth

import android.app.Activity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.SaudeRepository

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AuthScreen(
    viewModel: AuthViewModel,
    repository: SaudeRepository,
    onAuthSuccess: () -> Unit
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val uiState by viewModel.uiState.collectAsState()
    val isRegistering by viewModel.isRegistering.collectAsState()
    val selectedRole by viewModel.selectedRole.collectAsState()

    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var localError by remember { mutableStateOf("") }

    var showGovBrDialog by remember { mutableStateOf(false) }
    var showForgotDialog by remember { mutableStateOf(false) }
    var forgotEmail by remember { mutableStateOf("") }
    var forgotMessage by remember { mutableStateOf("") }

    val webClientId = context.getString(R.string.default_web_client_id)

    LaunchedEffect(uiState) {
        if (uiState is AuthUiState.Success) {
            onAuthSuccess()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (isRegistering) "Criar Conta — SaúdePerto" else "Entrar — SaúdePerto") },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    titleContentColor = MaterialTheme.colorScheme.onPrimaryContainer
                )
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .background(MaterialTheme.colorScheme.background)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Top
        ) {
            Spacer(modifier = Modifier.height(12.dp))

            Text(
                text = "SaúdePerto",
                style = MaterialTheme.typography.headlineLarge,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = if (isRegistering) "Cadastre-se para localizar unidades e registrar atendimentos" else "Acesse sua conta para continuar",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(24.dp))

            // Seleção de Perfil
            Text(
                text = "Tipo de Perfil:",
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.align(Alignment.Start)
            )
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedButton(
                    onClick = { viewModel.setRole("patient") },
                    modifier = Modifier.weight(1f).testTag("role_patient_btn"),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = if (selectedRole == "patient") MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface
                    )
                ) {
                    Text("Paciente / Cidadão")
                }
                OutlinedButton(
                    onClick = { viewModel.setRole("establishment") },
                    modifier = Modifier.weight(1f).testTag("role_establishment_btn"),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = if (selectedRole == "establishment") MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface
                    )
                ) {
                    Text("Estabelecimento")
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            if (isRegistering) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Nome Completo") },
                    leadingIcon = { Icon(Icons.Default.Person, contentDescription = "Nome") },
                    modifier = Modifier.fillMaxWidth().testTag("name_input"),
                    shape = RoundedCornerShape(12.dp),
                    singleLine = true
                )
                Spacer(modifier = Modifier.height(16.dp))
            }

            OutlinedTextField(
                value = email,
                onValueChange = { email = it },
                label = { Text("E-mail") },
                leadingIcon = { Icon(Icons.Default.Email, contentDescription = "E-mail") },
                modifier = Modifier.fillMaxWidth().testTag("email_input"),
                shape = RoundedCornerShape(12.dp),
                singleLine = true
            )

            Spacer(modifier = Modifier.height(16.dp))

            OutlinedTextField(
                value = password,
                onValueChange = { password = it },
                label = { Text("Senha") },
                leadingIcon = { Icon(Icons.Default.Lock, contentDescription = "Senha") },
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth().testTag("password_input"),
                shape = RoundedCornerShape(12.dp),
                singleLine = true
            )

            if (isRegistering) {
                Spacer(modifier = Modifier.height(16.dp))
                OutlinedTextField(
                    value = confirmPassword,
                    onValueChange = { confirmPassword = it },
                    label = { Text("Confirmar Senha") },
                    leadingIcon = { Icon(Icons.Default.Lock, contentDescription = "Confirmar Senha") },
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth().testTag("confirm_password_input"),
                    shape = RoundedCornerShape(12.dp),
                    singleLine = true
                )
            }

            Spacer(modifier = Modifier.height(24.dp))

            if (uiState is AuthUiState.Loading) {
                CircularProgressIndicator(modifier = Modifier.testTag("loading_progress"))
            } else {
                Button(
                    onClick = {
                        localError = ""
                        if (isRegistering) {
                            if (name.isBlank()) {
                                localError = "Preencha o nome completo."
                                return@Button
                            }
                            if (password != confirmPassword) {
                                localError = "As senhas não coincidem."
                                return@Button
                            }
                        }
                        viewModel.signInWithEmail(context, email, password, name, selectedRole, repository)
                    },
                    modifier = Modifier.fillMaxWidth().height(50.dp).testTag("submit_auth_btn"),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text(if (isRegistering) "Cadastrar Conta" else "Entrar", fontSize = 16.sp)
                }

                Spacer(modifier = Modifier.height(12.dp))

                OutlinedButton(
                    onClick = {
                        if (activity != null) {
                            viewModel.signInWithGoogle(activity, webClientId, repository)
                        }
                    },
                    modifier = Modifier.fillMaxWidth().height(50.dp).testTag("google_signin_btn"),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("Entrar com Google", fontSize = 16.sp)
                }

                Spacer(modifier = Modifier.height(8.dp))

                TextButton(
                    onClick = { showGovBrDialog = true },
                    modifier = Modifier.testTag("govbr_info_btn")
                ) {
                    Text("Entrar com Gov.br (Informações)")
                }
            }

            if (localError.isNotBlank()) {
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = localError,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.testTag("local_error_text")
                )
            }

            if (uiState is AuthUiState.Error) {
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = (uiState as AuthUiState.Error).message,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.testTag("error_text")
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(
                    onClick = {
                        localError = ""
                        viewModel.toggleMode(!isRegistering)
                    },
                    modifier = Modifier.testTag("toggle_mode_btn")
                ) {
                    Text(if (isRegistering) "Já tenho conta? Entrar" else "Não tem conta? Cadastre-se")
                }

                if (!isRegistering) {
                    TextButton(
                        onClick = { showForgotDialog = true },
                        modifier = Modifier.testTag("forgot_password_btn")
                    ) {
                        Text("Esqueceu a senha?")
                    }
                }
            }
        }
    }

    if (showGovBrDialog) {
        AlertDialog(
            onDismissRequest = { showGovBrDialog = false },
            title = { Text("Integração Gov.br") },
            text = {
                Text("O acesso via Gov.br requer credenciais oficiais do governo federal brasileiro para autenticação unificada. Atualmente, o SaúdePerto utiliza autenticação segura por e-mail/senha e Conta Google para acesso rápido e protegido.")
            },
            confirmButton = {
                TextButton(onClick = { showGovBrDialog = false }) {
                    Text("Entendi")
                }
            }
        )
    }

    if (showForgotDialog) {
        AlertDialog(
            onDismissRequest = { showForgotDialog = false },
            title = { Text("Recuperar Senha") },
            text = {
                Column {
                    Text("Digite seu e-mail cadastrado:")
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedTextField(
                        value = forgotEmail,
                        onValueChange = { forgotEmail = it },
                        label = { Text("E-mail") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    if (forgotMessage.isNotBlank()) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(forgotMessage, color = MaterialTheme.colorScheme.primary)
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    viewModel.recoverPassword(forgotEmail) { success, msg ->
                        forgotMessage = msg
                    }
                }) {
                    Text("Enviar")
                }
            },
            dismissButton = {
                TextButton(onClick = { showForgotDialog = false }) {
                    Text("Fechar")
                }
            }
        )
    }
}
