package com.example.ui.tabs

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.example.data.Establishment
import com.example.data.PlacesSearchError
import com.example.data.SaudeDomainUtils
import com.example.ui.main.MainViewModel
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.model.BitmapDescriptorFactory
import com.google.android.gms.maps.model.CameraPosition
import com.google.android.gms.maps.model.LatLng
import com.google.maps.android.compose.*
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MapTab(
    viewModel: MainViewModel,
    onBookAppointment: (Establishment) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val establishments by viewModel.establishments.collectAsState()
    val currentUser by viewModel.currentUser.collectAsState()
    val locationMode by viewModel.locationMode.collectAsState()
    val currentLocationName by viewModel.currentLocationName.collectAsState()
    val userLat by viewModel.userLatitude.collectAsState()
    val userLng by viewModel.userLongitude.collectAsState()
    val searchRadius by viewModel.searchRadiusMeters.collectAsState()
    val isLoadingPlaces by viewModel.isLoadingPlaces.collectAsState()
    val placesSearchError by viewModel.placesSearchError.collectAsState()
    val locationError by viewModel.locationError.collectAsState()

    var searchQuery by remember { mutableStateOf("") }
    var selectedTypeFilter by remember { mutableStateOf("Todos") }
    var selectedEstablishment by remember { mutableStateOf<Establishment?>(null) }
    var showFullDetailDialog by remember { mutableStateOf(false) }
    var showRadiusMenu by remember { mutableStateOf(false) }
    var showManualLocationPicker by remember { mutableStateOf(false) }
    var permissionDenied by remember { mutableStateOf(false) }

    val filterTypes = listOf("Todos", "Hospitais", "UPAs", "UBS", "Clínicas", "Farmácias", "Laboratórios", "Favoritos")

    val hasLocationPermission = ContextCompat.checkSelfPermission(
        context, Manifest.permission.ACCESS_FINE_LOCATION
    ) == PackageManager.PERMISSION_GRANTED ||
        ContextCompat.checkSelfPermission(
            context, Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

    val locationManager = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
    val isGpsEnabled = locationManager?.isProviderEnabled(LocationManager.GPS_PROVIDER) == true ||
        locationManager?.isProviderEnabled(LocationManager.NETWORK_PROVIDER) == true

    val hasValidLocation = userLat != null && userLng != null
    val initialPos = if (hasValidLocation) {
        LatLng(userLat!!, userLng!!)
    } else {
        // Neutral overview before GPS or manual location resolves (never runs search here)
        LatLng(-14.2350, -51.9253)
    }
    val initialZoom = if (hasValidLocation) 14.5f else 4f

    val cameraPositionState = rememberCameraPositionState {
        position = CameraPosition.fromLatLngZoom(initialPos, initialZoom)
    }

    // Follow user location on first fix or major location switch (e.g. manual location / different city)
    var lastCameraSyncedLatLng by remember { mutableStateOf<LatLng?>(null) }
    LaunchedEffect(userLat, userLng, locationMode) {
        if (userLat != null && userLng != null) {
            val target = LatLng(userLat!!, userLng!!)
            val prev = lastCameraSyncedLatLng
            val jumpedFar = prev == null ||
                SaudeDomainUtils.haversineDistanceMeters(prev.latitude, prev.longitude, target.latitude, target.longitude) > 1500.0
            if (jumpedFar) {
                cameraPositionState.animate(
                    update = CameraUpdateFactory.newLatLngZoom(target, 14.5f),
                    durationMs = 800
                )
                lastCameraSyncedLatLng = target
            }
        }
    }

    val locationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        val fineGranted = permissions[Manifest.permission.ACCESS_FINE_LOCATION] ?: false
        val coarseGranted = permissions[Manifest.permission.ACCESS_COARSE_LOCATION] ?: false
        if (fineGranted || coarseGranted) {
            permissionDenied = false
            viewModel.startLocationUpdates(context)
        } else {
            permissionDenied = true
        }
    }

    LaunchedEffect(Unit) {
        if (locationMode == "device") {
            if (!hasLocationPermission) {
                locationPermissionLauncher.launch(
                    arrayOf(
                        Manifest.permission.ACCESS_FINE_LOCATION,
                        Manifest.permission.ACCESS_COARSE_LOCATION
                    )
                )
            } else {
                viewModel.startLocationUpdates(context)
            }
        } else {
            viewModel.refreshNearbyEstablishments(selectedTypeFilter)
        }
    }

    val activeCenterLat = viewModel.lastSearchedLat ?: userLat
    val activeCenterLng = viewModel.lastSearchedLng ?: userLng

    val filtered = remember(establishments, searchQuery, selectedTypeFilter, currentUser?.favorites) {
        establishments.filter { est ->
            val matchesSearch = searchQuery.isBlank() ||
                est.name.contains(searchQuery, ignoreCase = true) ||
                est.address.contains(searchQuery, ignoreCase = true) ||
                est.specialties.any { it.contains(searchQuery, ignoreCase = true) }

            val matchesType = when (selectedTypeFilter) {
                "Favoritos" -> currentUser?.favorites?.contains(est.id) == true
                else -> SaudeDomainUtils.matchesCategoryFilter(est.type, est.name, selectedTypeFilter)
            }
            matchesSearch && matchesType
        }
    }

    val cameraTarget = cameraPositionState.position.target
    val showSearchAreaButton = hasValidLocation &&
        !cameraPositionState.isMoving &&
        activeCenterLat != null &&
        activeCenterLng != null &&
        calculateDistance(activeCenterLat, activeCenterLng, cameraTarget.latitude, cameraTarget.longitude) > 1.2

    Box(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
        ) {
            // Header: Localização Atual, Raio Personalizável & Filtros
            Column(modifier = Modifier.padding(top = 8.dp, start = 16.dp, end = 16.dp, bottom = 6.dp)) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
                ) {
                    Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                Icon(
                                    imageVector = if (locationMode == "device") Icons.Default.MyLocation else Icons.Default.Place,
                                    contentDescription = "Modo de localização",
                                    tint = if (locationMode == "device") MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Column {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            text = if (locationMode == "device") "GPS em Tempo Real" else "Localização Manual",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = if (locationMode == "device") MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary
                                        )
                                        Text(
                                            " • Raio: ${searchRadius / 1000} km",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Text(
                                        text = currentLocationName,
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1
                                    )
                                }
                            }

                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(
                                    onClick = { showManualLocationPicker = true },
                                    modifier = Modifier.size(36.dp).testTag("manual_location_btn")
                                ) {
                                    Icon(
                                        Icons.Default.EditLocationAlt,
                                        contentDescription = "Definir local manualmente",
                                        modifier = Modifier.size(19.dp),
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }

                                IconButton(
                                    onClick = { showRadiusMenu = true },
                                    modifier = Modifier.size(36.dp).testTag("radius_menu_btn")
                                ) {
                                    Icon(
                                        Icons.Default.Tune,
                                        contentDescription = "Ajustar raio de busca",
                                        modifier = Modifier.size(19.dp),
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }

                                IconButton(
                                    onClick = { viewModel.refreshNearbyEstablishments(selectedTypeFilter, forceRefresh = true) },
                                    modifier = Modifier.size(36.dp).testTag("refresh_places_btn")
                                ) {
                                    Icon(
                                        Icons.Default.Refresh,
                                        contentDescription = "Atualizar busca",
                                        modifier = Modifier.size(19.dp),
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }

                            DropdownMenu(
                                expanded = showRadiusMenu,
                                onDismissRequest = { showRadiusMenu = false }
                            ) {
                                SaudeDomainUtils.SUPPORTED_RADII_KM.forEach { km ->
                                    val meters = km * 1000
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                text = if (km == 5) "Raio: $km km (Padrão)" else "Raio: $km km",
                                                fontWeight = if (searchRadius == meters) FontWeight.Bold else FontWeight.Normal,
                                                color = if (searchRadius == meters) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                            )
                                        },
                                        leadingIcon = {
                                            if (searchRadius == meters) {
                                                Icon(Icons.Default.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                            }
                                        },
                                        onClick = {
                                            viewModel.setSearchRadius(meters)
                                            showRadiusMenu = false
                                        }
                                    )
                                }
                            }
                        }

                        if (isLoadingPlaces) {
                            Spacer(modifier = Modifier.height(6.dp))
                            LinearProgressIndicator(
                                modifier = Modifier.fillMaxWidth(),
                                color = MaterialTheme.colorScheme.primary,
                                trackColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.15f)
                            )
                        }
                    }
                }

                // Alerts: Permission Denied or GPS Disabled
                if (locationMode == "device") {
                    if (permissionDenied || !hasLocationPermission) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Card(
                            colors = CardDefaults.cardColors(containerColor = Color(0xFFFFE4E6)),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Icon(Icons.Default.LocationDisabled, contentDescription = null, tint = Color(0xFFE11D48), modifier = Modifier.size(20.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    "Permissão de GPS negada. Ative o GPS ou defina o endereço manualmente.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color(0xFF9F1239),
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(
                                    onClick = {
                                        locationPermissionLauncher.launch(
                                            arrayOf(
                                                Manifest.permission.ACCESS_FINE_LOCATION,
                                                Manifest.permission.ACCESS_COARSE_LOCATION
                                            )
                                        )
                                    }
                                ) {
                                    Text("Permitir", color = Color(0xFFE11D48), fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                }
                                TextButton(onClick = { showManualLocationPicker = true }) {
                                    Text("Manual", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                }
                            }
                        }
                    } else if (!isGpsEnabled) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Card(
                            colors = CardDefaults.cardColors(containerColor = Color(0xFFFEF3C7)),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Icon(Icons.Default.GpsOff, contentDescription = null, tint = Color(0xFFD97706), modifier = Modifier.size(20.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    "O GPS está desativado no aparelho. Ative a localização para buscar unidades próximas.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color(0xFF92400E),
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(onClick = {
                                    context.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
                                }) {
                                    Text("Ativar GPS", color = Color(0xFFD97706), fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                }
                                TextButton(onClick = { showManualLocationPicker = true }) {
                                    Text("Manual", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                // Search Box
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("Pesquisar hospitais, UPAs, UBS, farmácias...") },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = "Buscar", tint = MaterialTheme.colorScheme.primary) },
                    trailingIcon = if (searchQuery.isNotBlank()) {
                        {
                            IconButton(onClick = { searchQuery = "" }) {
                                Icon(Icons.Default.Close, contentDescription = "Limpar busca", modifier = Modifier.size(18.dp))
                            }
                        }
                    } else null,
                    modifier = Modifier.fillMaxWidth().testTag("map_search_input"),
                    shape = RoundedCornerShape(12.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                        unfocusedBorderColor = MaterialTheme.colorScheme.outline,
                        focusedContainerColor = MaterialTheme.colorScheme.surface,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surface
                    ),
                    singleLine = true
                )

                Spacer(modifier = Modifier.height(6.dp))

                // Seletor Rápido de Raio (1, 3, 5, 10, 15, 20, 30 km)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Raio:",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(end = 6.dp)
                    )
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(SaudeDomainUtils.SUPPORTED_RADII_KM) { km ->
                            val meters = km * 1000
                            val selected = searchRadius == meters
                            FilterChip(
                                selected = selected,
                                onClick = { viewModel.setSearchRadius(meters) },
                                modifier = Modifier.testTag("radius_chip_${km}km"),
                                label = { Text("${km} km", fontSize = 12.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.secondary,
                                    selectedLabelColor = Color.White
                                )
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(4.dp))

                // Filter Chips por Categoria
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(filterTypes) { type ->
                        FilterChip(
                            selected = selectedTypeFilter == type,
                            onClick = {
                                selectedTypeFilter = type
                                viewModel.refreshNearbyEstablishments(type)
                            },
                            modifier = Modifier.testTag("category_chip_$type"),
                            label = { Text(type, fontSize = 12.sp) },
                            leadingIcon = if (selectedTypeFilter == type) {
                                { Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(14.dp)) }
                            } else null,
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primary,
                                selectedLabelColor = Color.White,
                                selectedLeadingIconColor = Color.White
                            )
                        )
                    }
                }

                // Legend row for map markers (Blue is exclusive to User)
                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    LegendItem(color = Color(0xFF0284C7), label = "Você")
                    LegendItem(color = Color(0xFFDC2626), label = "Hospital")
                    LegendItem(color = Color(0xFFB91C1C), label = "UPA")
                    LegendItem(color = Color(0xFFEA580C), label = "UBS")
                    LegendItem(color = Color(0xFF16A34A), label = "Farmácia")
                    LegendItem(color = Color(0xFF7C3AED), label = "Clínica")
                    LegendItem(color = Color(0xFFC026D3), label = "Lab")
                }
            }

            // Real Google Map View
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(250.dp)
            ) {
                GoogleMap(
                    modifier = Modifier.fillMaxSize(),
                    cameraPositionState = cameraPositionState,
                    properties = MapProperties(
                        isMyLocationEnabled = (locationMode == "device" && hasLocationPermission)
                    ),
                    uiSettings = MapUiSettings(
                        zoomControlsEnabled = true,
                        myLocationButtonEnabled = false,
                        compassEnabled = true
                    ),
                    onMapLoaded = {
                        android.util.Log.d("MapTab", "GoogleMap carregado com sucesso")
                    }
                ) {
                    // Search radius visual boundary
                    if (activeCenterLat != null && activeCenterLng != null) {
                        Circle(
                            center = LatLng(activeCenterLat, activeCenterLng),
                            radius = searchRadius.toDouble(),
                            fillColor = Color(0x140D9488),
                            strokeColor = Color(0x660D9488),
                            strokeWidth = 2f
                        )
                    }

                    // Blue dot exclusive to current user location
                    if (userLat != null && userLng != null) {
                        val userLatLng = LatLng(userLat!!, userLng!!)

                        if (locationMode == "device") {
                            Circle(
                                center = userLatLng,
                                radius = 45.0,
                                fillColor = Color(0x330284C7),
                                strokeColor = Color(0x880284C7),
                                strokeWidth = 2f
                            )
                            Circle(
                                center = userLatLng,
                                radius = 12.0,
                                fillColor = Color(0xFF0284C7),
                                strokeColor = Color.White,
                                strokeWidth = 3.5f
                            )
                        } else {
                            Marker(
                                state = MarkerState(position = userLatLng),
                                title = "Ponto de Referência Manual",
                                snippet = currentLocationName,
                                icon = BitmapDescriptorFactory.defaultMarker(BitmapDescriptorFactory.HUE_AZURE)
                            )
                        }
                    }

                    // Health establishment markers (distinct colors, never blue)
                    filtered.forEach { est ->
                        if (est.latitude != 0.0 && est.longitude != 0.0) {
                            val pos = LatLng(est.latitude, est.longitude)
                            Marker(
                                state = MarkerState(position = pos),
                                title = est.name,
                                snippet = "${est.type} • ${est.address}",
                                icon = BitmapDescriptorFactory.defaultMarker(getCategoryMarkerHue(est.type)),
                                onClick = {
                                    selectedEstablishment = est
                                    scope.launch {
                                        cameraPositionState.animate(
                                            update = CameraUpdateFactory.newLatLng(pos),
                                            durationMs = 500
                                        )
                                    }
                                    false
                                }
                            )
                        }
                    }
                }

                // Button to search in newly panned map region
                if (showSearchAreaButton) {
                    Surface(
                        onClick = {
                            viewModel.searchInArea(
                                cameraTarget.latitude,
                                cameraTarget.longitude,
                                selectedTypeFilter,
                                forceRefresh = true
                            )
                        },
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = 10.dp)
                            .testTag("search_this_area_btn"),
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.surface,
                        shadowElevation = 4.dp,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                Icons.Default.Search,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                "Buscar nesta área",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }

                // Recenter Button: Returns to user's real location smoothly
                FloatingActionButton(
                    onClick = {
                        if (userLat != null && userLng != null) {
                            scope.launch {
                                cameraPositionState.animate(
                                    update = CameraUpdateFactory.newLatLngZoom(
                                        LatLng(userLat!!, userLng!!), 15f
                                    ),
                                    durationMs = 700
                                )
                            }
                            viewModel.searchInArea(userLat!!, userLng!!, selectedTypeFilter)
                        }
                        if (locationMode == "device") {
                            viewModel.recenterLocation(context)
                            viewModel.startLocationUpdates(context)
                        }
                    },
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 12.dp, bottom = if (selectedEstablishment != null) 104.dp else 12.dp)
                        .size(48.dp)
                        .testTag("recenter_location_btn"),
                    containerColor = MaterialTheme.colorScheme.surface,
                    elevation = FloatingActionButtonDefaults.elevation(defaultElevation = 4.dp)
                ) {
                    Icon(
                        Icons.Default.MyLocation,
                        contentDescription = "Centralizar na minha localização",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp)
                    )
                }

                // Quick Preview Card overlay for tapped marker
                selectedEstablishment?.let { est ->
                    val refLat = activeCenterLat ?: userLat
                    val refLng = activeCenterLng ?: userLng
                    val distanceKm = if (refLat != null && refLng != null) {
                        calculateDistance(refLat, refLng, est.latitude, est.longitude)
                    } else 0.0

                    Card(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        shape = RoundedCornerShape(12.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        elevation = CardDefaults.cardElevation(defaultElevation = 6.dp)
                    ) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                    Box(
                                        modifier = Modifier
                                            .size(10.dp)
                                            .clip(CircleShape)
                                            .background(getCategoryColor(est.type))
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = est.name,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1
                                    )
                                }
                                IconButton(
                                    onClick = { selectedEstablishment = null },
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Icon(Icons.Default.Close, contentDescription = "Fechar", modifier = Modifier.size(16.dp))
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "${est.type} • %.1f km de distância".format(distanceKm),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = est.openHours,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            Text(
                                text = est.address,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1
                            )

                            Spacer(modifier = Modifier.height(6.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(
                                    onClick = {
                                        openGoogleMapsDirections(context, userLat, userLng, est.latitude, est.longitude)
                                    },
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(8.dp),
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                                ) {
                                    Icon(Icons.Default.Directions, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Como Chegar", fontSize = 11.sp)
                                }

                                Button(
                                    onClick = { showFullDetailDialog = true },
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(8.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                                ) {
                                    Text("Ver Detalhes", fontSize = 11.sp)
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            // Synchronized List of Establishments
            Column(
                modifier = Modifier
                    .padding(horizontal = 16.dp)
                    .weight(1f)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Unidades Encontradas (${filtered.size})",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = "Raio: ${searchRadius / 1000} km",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Bold
                    )
                }

                Spacer(modifier = Modifier.height(6.dp))

                if (userLat == null || userLng == null) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.padding(16.dp)
                        ) {
                            if (locationMode == "device" && (permissionDenied || !hasLocationPermission)) {
                                Icon(
                                    Icons.Default.LocationDisabled,
                                    contentDescription = null,
                                    modifier = Modifier.size(44.dp),
                                    tint = MaterialTheme.colorScheme.error
                                )
                                Spacer(modifier = Modifier.height(10.dp))
                                Text(
                                    text = "Permissão de localização negada",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onBackground
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = "Autorize o GPS ou informe manualmente sua cidade/endereço para buscar unidades próximas.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(modifier = Modifier.height(10.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(onClick = {
                                        locationPermissionLauncher.launch(
                                            arrayOf(
                                                Manifest.permission.ACCESS_FINE_LOCATION,
                                                Manifest.permission.ACCESS_COARSE_LOCATION
                                            )
                                        )
                                    }) {
                                        Text("Permitir GPS")
                                    }
                                    OutlinedButton(onClick = { showManualLocationPicker = true }) {
                                        Text("Escolher Manual")
                                    }
                                }
                            } else if (locationError != null) {
                                Icon(
                                    Icons.Default.GpsOff,
                                    contentDescription = null,
                                    modifier = Modifier.size(44.dp),
                                    tint = MaterialTheme.colorScheme.error
                                )
                                Spacer(modifier = Modifier.height(10.dp))
                                Text(
                                    text = "Sinal GPS indisponível",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onBackground
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = locationError ?: "Não foi possível obter a localização atual.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(modifier = Modifier.height(10.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(onClick = { viewModel.retryLocation(context) }) {
                                        Text("Tentar Novamente")
                                    }
                                    OutlinedButton(onClick = { showManualLocationPicker = true }) {
                                        Text("Escolher Manual")
                                    }
                                }
                            } else {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(36.dp),
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Spacer(modifier = Modifier.height(12.dp))
                                Text(
                                    "Obtendo localização pelo GPS...",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                TextButton(onClick = { showManualLocationPicker = true }) {
                                    Text("Ou escolher endereço manualmente", color = MaterialTheme.colorScheme.primary)
                                }
                            }
                        }
                    }
                } else if (isLoadingPlaces && filtered.isEmpty()) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(34.dp),
                                color = MaterialTheme.colorScheme.primary
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            Text(
                                "Buscando unidades de saúde num raio de ${searchRadius / 1000} km...",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                } else if (placesSearchError != null && filtered.isEmpty()) {
                    val err = placesSearchError!!
                    val (errIcon, containerColor, contentColor) = when (err) {
                        is PlacesSearchError.NoInternet -> Triple(Icons.Default.WifiOff, Color(0xFFFFE4E6), Color(0xFF9F1239))
                        is PlacesSearchError.PermissionDenied403 -> Triple(Icons.Default.Lock, Color(0xFFFFE4E6), Color(0xFF9F1239))
                        is PlacesSearchError.ApiKeyMissing -> Triple(Icons.Default.VpnKey, Color(0xFFFFE4E6), Color(0xFF9F1239))
                        is PlacesSearchError.ApiNotActivated -> Triple(Icons.Default.CloudOff, Color(0xFFFEF3C7), Color(0xFF92400E))
                        is PlacesSearchError.QuotaExceeded -> Triple(Icons.Default.HourglassEmpty, Color(0xFFFEF3C7), Color(0xFF92400E))
                        is PlacesSearchError.ServerTimeout -> Triple(Icons.Default.Schedule, Color(0xFFFEF3C7), Color(0xFF92400E))
                        is PlacesSearchError.ServerConnectionError -> Triple(Icons.Default.CloudSync, Color(0xFFFFE4E6), Color(0xFF9F1239))
                        is PlacesSearchError.UnknownError -> Triple(Icons.Default.ErrorOutline, Color(0xFFFFE4E6), Color(0xFF9F1239))
                    }
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = containerColor),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("places_error_card")
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Icon(
                                    imageVector = errIcon,
                                    contentDescription = null,
                                    modifier = Modifier.size(40.dp),
                                    tint = contentColor
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                    text = err.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = contentColor
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = err.message,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = contentColor
                                )
                                Spacer(modifier = Modifier.height(12.dp))
                                Button(
                                    onClick = {
                                        if (locationMode == "device" && (userLat == null || userLng == null)) {
                                            viewModel.retryLocation(context)
                                        } else {
                                            if (locationMode == "device" && hasLocationPermission) {
                                                viewModel.startLocationUpdates(context)
                                            }
                                            viewModel.refreshNearbyEstablishments(selectedTypeFilter, forceRefresh = true)
                                        }
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                                ) {
                                    Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Tentar Novamente")
                                }
                            }
                        }
                    }
                } else if (filtered.isEmpty()) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.padding(16.dp)
                        ) {
                            Icon(
                                imageVector = if (selectedTypeFilter == "Favoritos") Icons.Default.FavoriteBorder else Icons.Default.LocationOff,
                                contentDescription = null,
                                modifier = Modifier.size(44.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = if (selectedTypeFilter == "Favoritos") {
                                    "Você ainda não favoritou nenhuma unidade de saúde."
                                } else {
                                    "Nenhuma unidade de saúde encontrada neste raio de ${searchRadius / 1000} km."
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onBackground
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = if (selectedTypeFilter == "Favoritos") {
                                    "Toque no coração em qualquer unidade encontrada no mapa para salvá-la aqui."
                                } else {
                                    "Aumente o raio de busca ou altere a categoria selecionada."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (selectedTypeFilter != "Favoritos") {
                                val nextRadiusKm = SaudeDomainUtils.SUPPORTED_RADII_KM.firstOrNull { it * 1000 > searchRadius }
                                if (nextRadiusKm != null) {
                                    Spacer(modifier = Modifier.height(10.dp))
                                    Button(
                                        onClick = { viewModel.setSearchRadius(nextRadiusKm * 1000) },
                                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                                    ) {
                                        Text("Expandir Raio para $nextRadiusKm km")
                                    }
                                }
                            }
                        }
                    }
                } else {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        items(filtered, key = { it.id }) { est ->
                            val refLat = activeCenterLat ?: userLat!!
                            val refLng = activeCenterLng ?: userLng!!
                            val distanceKm = calculateDistance(refLat, refLng, est.latitude, est.longitude)
                            val isFav = currentUser?.favorites?.contains(est.id) == true
                            val isSelected = selectedEstablishment?.id == est.id

                            EstablishmentCard(
                                establishment = est,
                                distanceKm = distanceKm,
                                isFavorite = isFav,
                                isSelected = isSelected,
                                originLat = userLat,
                                originLng = userLng,
                                onClick = {
                                    selectedEstablishment = est
                                    scope.launch {
                                        cameraPositionState.animate(
                                            update = CameraUpdateFactory.newLatLngZoom(
                                                LatLng(est.latitude, est.longitude),
                                                16f
                                            ),
                                            durationMs = 600
                                        )
                                    }
                                },
                                onToggleFavorite = { viewModel.toggleFavorite(est.id) },
                                onBook = { onBookAppointment(est) }
                            )
                        }
                    }
                }
            }
        }
    }

    // Modal Completo de Detalhes da Unidade
    if (showFullDetailDialog && selectedEstablishment != null) {
        val est = selectedEstablishment!!
        val refLat = activeCenterLat ?: userLat
        val refLng = activeCenterLng ?: userLng
        val distanceKm = if (refLat != null && refLng != null) {
            calculateDistance(refLat, refLng, est.latitude, est.longitude)
        } else 0.0
        val isFav = currentUser?.favorites?.contains(est.id) == true

        AlertDialog(
            onDismissRequest = { showFullDetailDialog = false },
            title = {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        est.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = { viewModel.toggleFavorite(est.id) }) {
                        Icon(
                            imageVector = if (isFav) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                            contentDescription = "Favoritar",
                            tint = if (isFav) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Badge(containerColor = getCategoryColor(est.type).copy(alpha = 0.15f)) {
                            Text(
                                est.type,
                                color = getCategoryColor(est.type),
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                        if (distanceKm > 0.0) {
                            Text(
                                "%.1f km de você".format(distanceKm),
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }

                    Text("Endereço: ${est.address}", style = MaterialTheme.typography.bodyMedium)
                    if (est.phone.isNotBlank()) {
                        Text("Telefone: ${est.phone}", style = MaterialTheme.typography.bodyMedium)
                    }
                    Text("Horário: ${est.openHours}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("Avaliação: ${est.rating}", style = MaterialTheme.typography.bodySmall)

                    if (est.specialties.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text("Especialidades / Serviços:", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium)
                        est.specialties.forEach { spec ->
                            Text("• $spec", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                openGoogleMapsDirections(context, userLat, userLng, est.latitude, est.longitude)
                            },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Icon(Icons.Default.Directions, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Como Chegar", fontSize = 12.sp)
                        }

                        if (est.phone.isNotBlank()) {
                            OutlinedButton(
                                onClick = {
                                    val intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:${est.phone.replace(Regex("[^0-9]"), "")}"))
                                    context.startActivity(intent)
                                },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Icon(Icons.Default.Phone, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Ligar", fontSize = 12.sp)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showFullDetailDialog = false
                        onBookAppointment(est)
                    },
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                ) {
                    Text("Agendar Atendimento")
                }
            },
            dismissButton = {
                TextButton(onClick = { showFullDetailDialog = false }) {
                    Text("Fechar", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        )
    }

    if (showManualLocationPicker) {
        ManualLocationPickerDialog(
            initialLat = userLat,
            initialLng = userLng,
            onDismiss = { showManualLocationPicker = false },
            onConfirmLocation = { address, lat, lng ->
                viewModel.setManualLocation(address, lat, lng) {
                    showManualLocationPicker = false
                }
            },
            viewModel = viewModel
        )
    }
}

fun openGoogleMapsDirections(
    context: Context,
    originLat: Double?,
    originLng: Double?,
    destLat: Double,
    destLng: Double
) {
    val url = if (originLat != null && originLng != null) {
        "https://www.google.com/maps/dir/?api=1&origin=$originLat,$originLng&destination=$destLat,$destLng&travelmode=driving"
    } else {
        "https://www.google.com/maps/dir/?api=1&destination=$destLat,$destLng&travelmode=driving"
    }
    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
    context.startActivity(intent)
}

@Composable
fun LegendItem(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(color)
        )
        Spacer(modifier = Modifier.width(3.dp))
        Text(text = label, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

fun getCategoryMarkerHue(type: String): Float {
    return when {
        type.contains("UPA", ignoreCase = true) || type.contains("Pronto", ignoreCase = true) -> BitmapDescriptorFactory.HUE_RED
        type.contains("Hospital", ignoreCase = true) -> BitmapDescriptorFactory.HUE_RED
        type.contains("UBS", ignoreCase = true) || type.contains("Posto", ignoreCase = true) -> BitmapDescriptorFactory.HUE_ORANGE
        type.contains("Farmácia", ignoreCase = true) || type.contains("Farmacia", ignoreCase = true) || type.contains("Drogaria", ignoreCase = true) -> BitmapDescriptorFactory.HUE_GREEN
        type.contains("Laboratório", ignoreCase = true) || type.contains("Laboratorio", ignoreCase = true) -> BitmapDescriptorFactory.HUE_MAGENTA
        type.contains("Clínica", ignoreCase = true) || type.contains("Clinica", ignoreCase = true) -> BitmapDescriptorFactory.HUE_VIOLET
        else -> BitmapDescriptorFactory.HUE_ROSE
    }
}

fun getCategoryColor(type: String): Color {
    return when {
        type.contains("UPA", ignoreCase = true) || type.contains("Pronto", ignoreCase = true) -> Color(0xFFB91C1C)
        type.contains("Hospital", ignoreCase = true) -> Color(0xFFDC2626)
        type.contains("UBS", ignoreCase = true) || type.contains("Posto", ignoreCase = true) -> Color(0xFFEA580C)
        type.contains("Farmácia", ignoreCase = true) || type.contains("Farmacia", ignoreCase = true) || type.contains("Drogaria", ignoreCase = true) -> Color(0xFF16A34A)
        type.contains("Laboratório", ignoreCase = true) || type.contains("Laboratorio", ignoreCase = true) -> Color(0xFFC026D3)
        type.contains("Clínica", ignoreCase = true) || type.contains("Clinica", ignoreCase = true) -> Color(0xFF7C3AED)
        else -> Color(0xFFE11D48)
    }
}

@Composable
fun EstablishmentCard(
    establishment: Establishment,
    distanceKm: Double,
    isFavorite: Boolean,
    isSelected: Boolean,
    originLat: Double?,
    originLng: Double?,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit,
    onBook: () -> Unit
) {
    val context = LocalContext.current
    val categoryColor = getCategoryColor(establishment.type)

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() },
        shape = RoundedCornerShape(12.dp),
        border = if (isSelected) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        elevation = CardDefaults.cardElevation(defaultElevation = if (isSelected) 4.dp else 1.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isSelected) Color(0xFFF0FDFA) else MaterialTheme.colorScheme.surface
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(categoryColor)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = establishment.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                IconButton(onClick = onToggleFavorite) {
                    Icon(
                        imageVector = if (isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                        contentDescription = "Favoritar",
                        tint = if (isFavorite) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(modifier = Modifier.height(2.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Badge(containerColor = categoryColor.copy(alpha = 0.15f)) {
                    Text(
                        establishment.type,
                        color = categoryColor,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "%.1f km".format(distanceKm),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "• ${establishment.openHours}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = establishment.address,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2
            )

            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(
                        onClick = onClick,
                        shape = RoundedCornerShape(8.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Icon(Icons.Default.Map, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Ver no Mapa", fontSize = 12.sp)
                    }

                    OutlinedButton(
                        onClick = {
                            openGoogleMapsDirections(context, originLat, originLng, establishment.latitude, establishment.longitude)
                        },
                        shape = RoundedCornerShape(8.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Icon(Icons.Default.Directions, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Como Chegar", fontSize = 12.sp)
                    }
                }

                Button(
                    onClick = onBook,
                    shape = RoundedCornerShape(8.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier.testTag("book_from_map_btn_${establishment.id}")
                ) {
                    Text("Agendar", fontSize = 12.sp)
                }
            }
        }
    }
}

fun calculateDistance(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
    val results = FloatArray(1)
    Location.distanceBetween(lat1, lon1, lat2, lon2, results)
    return (results[0] / 1000.0)
}
