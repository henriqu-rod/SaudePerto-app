package com.example.ui.tabs

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.AddressSuggestion
import com.example.ui.main.MainViewModel
import com.google.android.gms.maps.model.CameraPosition
import com.google.android.gms.maps.model.LatLng
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.maps.android.compose.*
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileTab(
    viewModel: MainViewModel,
    onOpenEstablishmentPanel: () -> Unit,
    onLogout: () -> Unit
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val user by viewModel.currentUser.collectAsState()
    val establishments by viewModel.establishments.collectAsState()
    val authUser = Firebase.auth.currentUser

    val locationMode by viewModel.locationMode.collectAsState()
    val currentLocationName by viewModel.currentLocationName.collectAsState()
    val currentLat by viewModel.userLatitude.collectAsState()
    val currentLng by viewModel.userLongitude.collectAsState()

    var showEditProfileDialog by remember { mutableStateOf(false) }
    var editName by remember { mutableStateOf(user?.name ?: "") }
    var editPhone by remember { mutableStateOf(user?.phone ?: "") }
    var editAddress by remember { mutableStateOf(user?.address ?: "") }
    var editMessage by remember { mutableStateOf("") }

    var darkMode by remember { mutableStateOf(user?.darkMode ?: false) }
    var notifications by remember { mutableStateOf(user?.notificationsEnabled ?: true) }
    var largeText by remember { mutableStateOf(user?.textSizeLarge ?: false) }

    var showFavoritesDialog by remember { mutableStateOf(false) }
    var showSecurityDialog by remember { mutableStateOf(false) }
    var securityMessage by remember { mutableStateOf("") }

    // Manual Location Picker Dialog State
    var showManualLocationDialog by remember { mutableStateOf(false) }

    val locationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        val fineGranted = permissions[Manifest.permission.ACCESS_FINE_LOCATION] ?: false
        val coarseGranted = permissions[Manifest.permission.ACCESS_COARSE_LOCATION] ?: false
        if (fineGranted || coarseGranted) {
            viewModel.setLocationMode("device", context)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Meu Perfil & Configurações") }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .background(MaterialTheme.colorScheme.background)
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Avatar & Basic Info
            Surface(
                modifier = Modifier.size(80.dp),
                shape = RoundedCornerShape(40.dp),
                color = MaterialTheme.colorScheme.primaryContainer
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        Icons.Default.Person,
                        contentDescription = "Avatar",
                        modifier = Modifier.size(44.dp),
                        tint = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            Text(
                text = user?.name ?: authUser?.displayName ?: "Usuário SaúdePerto",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = user?.email ?: authUser?.email ?: "",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(modifier = Modifier.height(8.dp))
            Badge(containerColor = MaterialTheme.colorScheme.secondaryContainer) {
                Text(
                    text = if (user?.role == "establishment") "Perfil: Estabelecimento / Unidade" else "Perfil: Paciente / Cidadão",
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }

            Spacer(modifier = Modifier.height(20.dp))

            // SEÇÃO: MINHA LOCALIZAÇÃO
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "Minha Localização",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold
                        )
                        Badge(
                            containerColor = if (locationMode == "device") MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.secondaryContainer
                        ) {
                            Text(
                                text = if (locationMode == "device") "GPS Ativo" else "Manual",
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                fontSize = 11.sp
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Local de referência atual:",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = currentLocationName,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold
                    )

                    Spacer(modifier = Modifier.height(16.dp))
                    Divider()
                    Spacer(modifier = Modifier.height(12.dp))

                    // OPÇÃO 1 — Usar localização exata do dispositivo (GPS)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Opção 1: GPS do Dispositivo", fontWeight = FontWeight.SemiBold)
                            Text(
                                "Obter coordenadas em tempo real enquanto usa o app",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = locationMode == "device",
                            onCheckedChange = { isChecked ->
                                if (isChecked) {
                                    locationPermissionLauncher.launch(
                                        arrayOf(
                                            Manifest.permission.ACCESS_FINE_LOCATION,
                                            Manifest.permission.ACCESS_COARSE_LOCATION
                                        )
                                    )
                                } else {
                                    viewModel.setLocationMode("manual", context)
                                }
                            }
                        )
                    }

                    Spacer(modifier = Modifier.height(12.dp))
                    Divider()
                    Spacer(modifier = Modifier.height(12.dp))

                    // OPÇÃO 2 — Escolher localização manualmente
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Text("Opção 2: Localização Manual", fontWeight = FontWeight.SemiBold)
                        Text(
                            "Escolha outro endereço, CEP ou ponto no mapa sem precisar estar no local",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(10.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = { showManualLocationDialog = true },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Icon(Icons.Default.Place, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(if (user?.manualAddress.isNullOrBlank()) "Definir Manual" else "Alterar Endereço")
                            }

                            if (!user?.manualAddress.isNullOrBlank() || locationMode == "manual") {
                                OutlinedButton(
                                    onClick = {
                                        viewModel.removeManualLocation {
                                            viewModel.startLocationUpdates(context)
                                        }
                                    },
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    Text("Restaurar GPS")
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Minha Conta
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text("Minha Conta", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                    Spacer(modifier = Modifier.height(12.dp))
                    ProfileMenuItem(icon = Icons.Default.Edit, title = "Editar Dados Pessoais", subtitle = "${user?.phone ?: "Sem telefone"} • ${user?.address ?: "Sem endereço"}") {
                        editName = user?.name ?: ""
                        editPhone = user?.phone ?: ""
                        editAddress = user?.address ?: ""
                        showEditProfileDialog = true
                    }
                    Divider(modifier = Modifier.padding(vertical = 8.dp))
                    ProfileMenuItem(icon = Icons.Default.Favorite, title = "Meus Favoritos", subtitle = "${user?.favorites?.size ?: 0} unidades salvas") {
                        showFavoritesDialog = true
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Preferências
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text("Preferências", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                    Spacer(modifier = Modifier.height(12.dp))
                    
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.DarkMode, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            Spacer(modifier = Modifier.width(12.dp))
                            Text("Modo Escuro")
                        }
                        Switch(
                            checked = darkMode,
                            onCheckedChange = {
                                darkMode = it
                                viewModel.updatePreferences(darkMode, notifications, largeText) {}
                            }
                        )
                    }

                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Notifications, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            Spacer(modifier = Modifier.width(12.dp))
                            Text("Notificações de Saúde")
                        }
                        Switch(
                            checked = notifications,
                            onCheckedChange = {
                                notifications = it
                                viewModel.updatePreferences(darkMode, notifications, largeText) {}
                            }
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Segurança & Logout
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text("Segurança & Sistema", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                    Spacer(modifier = Modifier.height(12.dp))
                    ProfileMenuItem(icon = Icons.Default.Security, title = "Segurança da Conta", subtitle = "Alterar senha / Recuperação") {
                        showSecurityDialog = true
                    }

                    if (user?.role == "establishment") {
                        Divider(modifier = Modifier.padding(vertical = 8.dp))
                        ProfileMenuItem(icon = Icons.Default.AdminPanelSettings, title = "Painel do Estabelecimento", subtitle = "Gerenciar agendamentos e estoque") {
                            onOpenEstablishmentPanel()
                        }
                    }

                    Divider(modifier = Modifier.padding(vertical = 8.dp))
                    ProfileMenuItem(icon = Icons.Default.ExitToApp, title = "Sair da Conta", subtitle = "Encerrar sessão atual") {
                        Firebase.auth.signOut()
                        onLogout()
                    }
                }
            }
        }
    }

    // DIALOG: SELEÇÃO MANUAL DE LOCALIZAÇÃO (Pesquisa, Sugestões e Mapa Interativo)
    if (showManualLocationDialog) {
        ManualLocationPickerDialog(
            initialLat = currentLat,
            initialLng = currentLng,
            onDismiss = { showManualLocationDialog = false },
            onConfirmLocation = { address, lat, lng ->
                viewModel.setManualLocation(address, lat, lng) {
                    showManualLocationDialog = false
                }
            },
            viewModel = viewModel
        )
    }

    if (showEditProfileDialog) {
        AlertDialog(
            onDismissRequest = { showEditProfileDialog = false },
            title = { Text("Editar Dados Pessoais") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = editName,
                        onValueChange = { editName = it },
                        label = { Text("Nome Completo") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = editPhone,
                        onValueChange = { editPhone = it },
                        label = { Text("Telefone / Celular") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = editAddress,
                        onValueChange = { editAddress = it },
                        label = { Text("Endereço Completo") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (editMessage.isNotBlank()) {
                        Text(editMessage, color = MaterialTheme.colorScheme.primary)
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    viewModel.updateProfile(editName, editPhone, editAddress) { success, msg ->
                        editMessage = msg
                        if (success) {
                            showEditProfileDialog = false
                        }
                    }
                }) {
                    Text("Salvar Alterações")
                }
            },
            dismissButton = {
                TextButton(onClick = { showEditProfileDialog = false }) {
                    Text("Cancelar")
                }
            }
        )
    }

    if (showFavoritesDialog) {
        val favIds = user?.favorites ?: emptyList()
        val favEsts = establishments.filter { favIds.contains(it.id) }

        AlertDialog(
            onDismissRequest = { showFavoritesDialog = false },
            title = { Text("Meus Favoritos") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    if (favEsts.isEmpty()) {
                        Text("Nenhum estabelecimento favoritado ainda.")
                    } else {
                        favEsts.forEach { est ->
                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp).fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(est.name, fontWeight = FontWeight.Bold)
                                        Text(est.type, style = MaterialTheme.typography.bodySmall)
                                    }
                                    IconButton(onClick = { viewModel.toggleFavorite(est.id) }) {
                                        Icon(Icons.Default.Delete, contentDescription = "Remover", tint = MaterialTheme.colorScheme.error)
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showFavoritesDialog = false }) {
                    Text("Fechar")
                }
            }
        )
    }

    if (showSecurityDialog) {
        AlertDialog(
            onDismissRequest = { showSecurityDialog = false },
            title = { Text("Segurança da Conta") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Deseja enviar um e-mail para redefinir sua senha?")
                    if (securityMessage.isNotBlank()) {
                        Text(securityMessage, color = MaterialTheme.colorScheme.primary)
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    val email = user?.email ?: authUser?.email
                    if (email != null) {
                        Firebase.auth.sendPasswordResetEmail(email).addOnCompleteListener { task ->
                            securityMessage = if (task.isSuccessful) "E-mail de redefinição enviado!" else "Erro ao enviar e-mail."
                        }
                    }
                }) {
                    Text("Enviar E-mail de Recuperação")
                }
            },
            dismissButton = {
                TextButton(onClick = { showSecurityDialog = false }) {
                    Text("Fechar")
                }
            }
        )
    }
}

@Composable
fun ManualLocationPickerDialog(
    initialLat: Double?,
    initialLng: Double?,
    onDismiss: () -> Unit,
    onConfirmLocation: (address: String, lat: Double, lng: Double) -> Unit,
    viewModel: MainViewModel
) {
    var searchQuery by remember { mutableStateOf("") }
    var suggestions by remember { mutableStateOf<List<AddressSuggestion>>(emptyList()) }
    var selectedLocation by remember {
        mutableStateOf(
            if (initialLat != null && initialLng != null) LatLng(initialLat, initialLng) else null
        )
    }
    var addressLabel by remember {
        mutableStateOf(
            if (initialLat != null && initialLng != null) "Calculando endereço..." else "Pesquise um endereço ou toque no mapa"
        )
    }
    val coroutineScope = rememberCoroutineScope()

    val startCameraTarget = selectedLocation ?: LatLng(-14.2350, -51.9253)
    val startZoom = if (selectedLocation != null) 15f else 4f
    val cameraPositionState = rememberCameraPositionState {
        position = CameraPosition.fromLatLngZoom(startCameraTarget, startZoom)
    }

    LaunchedEffect(selectedLocation) {
        val loc = selectedLocation
        if (loc != null) {
            val addr = viewModel.placesService.getAddressFromCoordinates(loc.latitude, loc.longitude)
            addressLabel = addr
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Escolher Localização Manualmente") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(440.dp)
            ) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { query ->
                        searchQuery = query
                        if (query.length >= 3) {
                            coroutineScope.launch {
                                suggestions = viewModel.searchAddressSuggestions(query)
                            }
                        } else {
                            suggestions = emptyList()
                        }
                    },
                    label = { Text("Pesquisar rua, bairro, cidade ou CEP") },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp),
                    singleLine = true
                )

                if (suggestions.isNotEmpty()) {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Column(modifier = Modifier.padding(4.dp)) {
                            suggestions.take(3).forEach { sugg ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            searchQuery = sugg.primaryText
                                            suggestions = emptyList()
                                            coroutineScope.launch {
                                                val coords = viewModel.getCoordinatesForSuggestion(sugg)
                                                if (coords != null) {
                                                    selectedLocation = coords
                                                    cameraPositionState.position = CameraPosition.fromLatLngZoom(coords, 15f)
                                                    addressLabel = sugg.fullText
                                                }
                                            }
                                        }
                                        .padding(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Default.Place, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Column {
                                        Text(sugg.primaryText, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodySmall)
                                        Text(sugg.secondaryText, style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "Toque no mapa para posicionar o marcador:",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(4.dp))

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                ) {
                    GoogleMap(
                        modifier = Modifier.fillMaxSize(),
                        cameraPositionState = cameraPositionState,
                        onMapClick = { latLng ->
                            selectedLocation = latLng
                        }
                    ) {
                        selectedLocation?.let { loc ->
                            Marker(
                                state = MarkerState(position = loc),
                                title = "Local Escolhido",
                                snippet = addressLabel,
                                draggable = true
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
                ) {
                    Text(
                        text = "📍 $addressLabel",
                        modifier = Modifier.padding(8.dp),
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        },
        confirmButton = {
            Button(
                enabled = selectedLocation != null,
                onClick = {
                    val loc = selectedLocation ?: return@Button
                    onConfirmLocation(addressLabel, loc.latitude, loc.longitude)
                }
            ) {
                Text("Confirmar e Salvar")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancelar")
            }
        }
    )
}

@Composable
fun ProfileMenuItem(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(24.dp))
        Spacer(modifier = Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(Icons.Default.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
