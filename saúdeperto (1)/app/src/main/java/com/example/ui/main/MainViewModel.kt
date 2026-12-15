package com.example.ui.main

import android.annotation.SuppressLint
import android.app.Application
import android.content.Context
import android.location.Location
import android.os.Looper
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.*
import com.google.android.gms.location.*
import com.google.android.gms.maps.model.LatLng
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = SaudeRepository(application)
    val placesService = PlacesService(application)
    private val fusedLocationClient = LocationServices.getFusedLocationProviderClient(application)

    private val _currentUser = MutableStateFlow<User?>(null)
    val currentUser: StateFlow<User?> = _currentUser.asStateFlow()

    private val _establishments = MutableStateFlow<List<Establishment>>(emptyList())
    val establishments: StateFlow<List<Establishment>> = _establishments.asStateFlow()

    private val _isLoadingPlaces = MutableStateFlow(false)
    val isLoadingPlaces: StateFlow<Boolean> = _isLoadingPlaces.asStateFlow()

    private val _medicaments = MutableStateFlow<List<Medicament>>(emptyList())
    val medicaments: StateFlow<List<Medicament>> = _medicaments.asStateFlow()

    private val _appointments = MutableStateFlow<List<Appointment>>(emptyList())
    val appointments: StateFlow<List<Appointment>> = _appointments.asStateFlow()

    private val _orders = MutableStateFlow<List<Order>>(emptyList())
    val orders: StateFlow<List<Order>> = _orders.asStateFlow()

    private val _establishmentAppointments = MutableStateFlow<List<Appointment>>(emptyList())
    val establishmentAppointments: StateFlow<List<Appointment>> = _establishmentAppointments.asStateFlow()

    private val _cart = MutableStateFlow<List<CartItem>>(emptyList())
    val cart: StateFlow<List<CartItem>> = _cart.asStateFlow()

    private val _selectedEstablishmentForBooking = MutableStateFlow<Establishment?>(null)
    val selectedEstablishmentForBooking: StateFlow<Establishment?> = _selectedEstablishmentForBooking.asStateFlow()

    // Location Mode: "device" (GPS) or "manual"
    private val _locationMode = MutableStateFlow("device")
    val locationMode: StateFlow<String> = _locationMode.asStateFlow()

    // Active coordinates used by map and search (null until determined by GPS or manual selection)
    private val _userLatitude = MutableStateFlow<Double?>(null)
    val userLatitude: StateFlow<Double?> = _userLatitude.asStateFlow()

    private val _userLongitude = MutableStateFlow<Double?>(null)
    val userLongitude: StateFlow<Double?> = _userLongitude.asStateFlow()

    private val _currentLocationName = MutableStateFlow("Aguardando sinal GPS...")
    val currentLocationName: StateFlow<String> = _currentLocationName.asStateFlow()

    // Search Radius in meters (default 5000m / 5km)
    private val _searchRadiusMeters = MutableStateFlow(SaudeDomainUtils.DEFAULT_RADIUS_METERS)
    val searchRadiusMeters: StateFlow<Int> = _searchRadiusMeters.asStateFlow()

    private var isLocationUpdatesRunning = false
    private var activeLocationCallback: LocationCallback? = null

    var lastSearchedLat: Double? = null
        private set
    var lastSearchedLng: Double? = null
        private set
    var currentCategory = "Todos"
        private set

    // Search cache to avoid redundant API calls when shrinking radius
    private var cachedCenterLat: Double? = null
    private var cachedCenterLng: Double? = null
    private var cachedRadiusMeters: Int = 0
    private var cachedCategory: String = ""
    private var cachedRawResults: List<Establishment> = emptyList()

    private val knownEstablishmentsById = mutableMapOf<String, Establishment>()

    private val _placesSearchError = MutableStateFlow<PlacesSearchError?>(null)
    val placesSearchError: StateFlow<PlacesSearchError?> = _placesSearchError.asStateFlow()

    private val _locationError = MutableStateFlow<String?>(null)
    val locationError: StateFlow<String?> = _locationError.asStateFlow()

    private var observedUid: String? = null
    private var userSessionJob: Job? = null
    private var searchJob: Job? = null
    private var gpsTimeoutJob: Job? = null
    private var activeSearchSeq: Long = 0L

    private val authStateListener = FirebaseAuth.AuthStateListener { auth ->
        syncUserSession(auth.currentUser?.uid)
    }

    init {
        Firebase.auth.addAuthStateListener(authStateListener)
        viewModelScope.launch {
            repository.seedInitialDataIfNeeded()
            repository.observeMedicaments().collect { list ->
                _medicaments.value = list
            }
        }
        syncUserSession(Firebase.auth.currentUser?.uid)
    }

    override fun onCleared() {
        super.onCleared()
        Firebase.auth.removeAuthStateListener(authStateListener)
        gpsTimeoutJob?.cancel()
        activeLocationCallback?.let {
            try {
                fusedLocationClient.removeLocationUpdates(it)
            } catch (_: Exception) {
            }
        }
    }

    private fun activeUid(): String = Firebase.auth.currentUser?.uid ?: ""

    fun syncUserSession(uid: String? = Firebase.auth.currentUser?.uid) {
        val normalizedUid = uid ?: ""
        if (normalizedUid.isBlank()) {
            observedUid = null
            userSessionJob?.cancel()
            _currentUser.value = null
            _appointments.value = emptyList()
            _orders.value = emptyList()
            _establishmentAppointments.value = emptyList()
            _selectedEstablishmentForBooking.value = null
            return
        }

        if (observedUid == normalizedUid && userSessionJob?.isActive == true) {
            return
        }
        observedUid = normalizedUid
        userSessionJob?.cancel()

        userSessionJob = viewModelScope.launch {
            val user = repository.getUser(normalizedUid)
            _currentUser.value = user

            if (user != null) {
                _locationMode.value = user.locationMode
                if (user.locationMode == "manual" && user.manualLatitude != 0.0 && user.manualLongitude != 0.0) {
                    _userLatitude.value = user.manualLatitude
                    _userLongitude.value = user.manualLongitude
                    _currentLocationName.value = user.manualAddress.ifBlank { "Localização manual salva" }
                    searchInArea(user.manualLatitude, user.manualLongitude, currentCategory)
                }
            }

            if (user?.role == "establishment") {
                launch {
                    repository.observeAppointmentsForEstablishment("est_1").collect { list ->
                        _establishmentAppointments.value = SaudeDomainUtils.sortAppointmentsNewestFirst(list)
                    }
                }
            }

            launch {
                repository.observeAppointmentsForUser(normalizedUid).collect { list ->
                    _appointments.value = SaudeDomainUtils.sortAppointmentsNewestFirst(list)
                }
            }

            launch {
                repository.observeOrdersForUser(normalizedUid).collect { list ->
                    _orders.value = list.sortedByDescending { it.createdAt?.seconds ?: Long.MIN_VALUE }
                }
            }
        }
    }

    fun selectEstablishmentForBooking(establishment: Establishment?) {
        _selectedEstablishmentForBooking.value = establishment
    }

    @SuppressLint("MissingPermission")
    fun startLocationUpdates(context: Context) {
        if (_locationMode.value == "manual") return
        _locationError.value = null

        val locationRequest = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 4000)
            .setMinUpdateIntervalMillis(2000)
            .setMinUpdateDistanceMeters(10f)
            .build()

        if (activeLocationCallback == null) {
            activeLocationCallback = object : LocationCallback() {
                override fun onLocationResult(result: LocationResult) {
                    result.lastLocation?.let { loc ->
                        if (_locationMode.value == "device") {
                            gpsTimeoutJob?.cancel()
                            _locationError.value = null
                            _userLatitude.value = loc.latitude
                            _userLongitude.value = loc.longitude

                            val distFromLastSearchKm = if (lastSearchedLat != null && lastSearchedLng != null) {
                                calculateDistance(lastSearchedLat!!, lastSearchedLng!!, loc.latitude, loc.longitude)
                            } else {
                                Double.MAX_VALUE
                            }

                            // Auto-refresh when user moves more than 350 meters
                            if (distFromLastSearchKm > 0.35) {
                                viewModelScope.launch {
                                    val addr = placesService.getAddressFromCoordinates(loc.latitude, loc.longitude)
                                    _currentLocationName.value = addr
                                }
                                searchInArea(loc.latitude, loc.longitude, currentCategory)
                            }
                        }
                    }
                }
            }
        }

        try {
            if (!isLocationUpdatesRunning && activeLocationCallback != null) {
                fusedLocationClient.requestLocationUpdates(
                    locationRequest,
                    activeLocationCallback!!,
                    Looper.getMainLooper()
                )
                isLocationUpdatesRunning = true
            }

            if (_userLatitude.value == null) {
                gpsTimeoutJob?.cancel()
                gpsTimeoutJob = viewModelScope.launch {
                    delay(12000)
                    if (_userLatitude.value == null && _locationMode.value == "device") {
                        _locationError.value = "Não foi possível obter o sinal GPS do aparelho. Verifique se a localização está ativada ou escolha o endereço manualmente."
                        Log.w("MainViewModel", "GPS fix timed out after 12s")
                    }
                }
            }

            fusedLocationClient.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, null)
                .addOnSuccessListener { loc ->
                    if (loc != null && _locationMode.value == "device") {
                        gpsTimeoutJob?.cancel()
                        _locationError.value = null
                        Log.d("MainViewModel", "GPS current location: ${loc.latitude}, ${loc.longitude}")
                        val movedEnough = lastSearchedLat == null || lastSearchedLng == null ||
                            calculateDistance(lastSearchedLat!!, lastSearchedLng!!, loc.latitude, loc.longitude) > 0.25
                        _userLatitude.value = loc.latitude
                        _userLongitude.value = loc.longitude
                        if (movedEnough) {
                            viewModelScope.launch {
                                val addr = placesService.getAddressFromCoordinates(loc.latitude, loc.longitude)
                                _currentLocationName.value = addr
                            }
                            searchInArea(loc.latitude, loc.longitude, currentCategory)
                        }
                    }
                }
                .addOnFailureListener { e ->
                    Log.w("MainViewModel", "getCurrentLocation failed", e)
                    if (_userLatitude.value == null && _locationMode.value == "device") {
                        _locationError.value = "Falha ao obter sinal GPS (${e.localizedMessage ?: "serviço indisponível"})."
                    }
                }

            fusedLocationClient.lastLocation
                .addOnSuccessListener { loc ->
                    if (loc != null && _locationMode.value == "device" && _userLatitude.value == null) {
                        gpsTimeoutJob?.cancel()
                        _locationError.value = null
                        Log.d("MainViewModel", "GPS last location: ${loc.latitude}, ${loc.longitude}")
                        _userLatitude.value = loc.latitude
                        _userLongitude.value = loc.longitude
                        viewModelScope.launch {
                            val addr = placesService.getAddressFromCoordinates(loc.latitude, loc.longitude)
                            _currentLocationName.value = addr
                        }
                        searchInArea(loc.latitude, loc.longitude, currentCategory)
                    }
                }
                .addOnFailureListener { e ->
                    Log.w("MainViewModel", "lastLocation failed", e)
                }
        } catch (e: Exception) {
            Log.e("MainViewModel", "Error starting location updates", e)
            if (_userLatitude.value == null) {
                _locationError.value = "Não foi possível iniciar o GPS neste aparelho."
            }
        }
    }

    fun retryLocation(context: Context) {
        _locationError.value = null
        lastSearchedLat = null
        lastSearchedLng = null
        startLocationUpdates(context)
    }

    @SuppressLint("MissingPermission")
    fun recenterLocation(context: Context) {
        if (_locationMode.value == "device") {
            try {
                fusedLocationClient.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, null)
                    .addOnSuccessListener { loc ->
                        if (loc != null) {
                            gpsTimeoutJob?.cancel()
                            _locationError.value = null
                            _userLatitude.value = loc.latitude
                            _userLongitude.value = loc.longitude
                            val distKm = if (lastSearchedLat != null && lastSearchedLng != null) {
                                calculateDistance(lastSearchedLat!!, lastSearchedLng!!, loc.latitude, loc.longitude)
                            } else Double.MAX_VALUE
                            if (distKm > 0.25) {
                                viewModelScope.launch {
                                    val addr = placesService.getAddressFromCoordinates(loc.latitude, loc.longitude)
                                    _currentLocationName.value = addr
                                }
                                searchInArea(loc.latitude, loc.longitude, currentCategory)
                            }
                        }
                    }
            } catch (_: Exception) {
            }
        }
    }

    fun setLocationMode(mode: String, context: Context) {
        _locationMode.value = mode
        val uid = activeUid()
        val user = _currentUser.value
        if (mode == "device") {
            // Reset search coords so next GPS fix triggers fresh search around real device location
            lastSearchedLat = null
            lastSearchedLng = null
            cachedCenterLat = null
            cachedCenterLng = null
            startLocationUpdates(context)
            val lat = _userLatitude.value
            val lng = _userLongitude.value
            if (lat != null && lng != null) {
                viewModelScope.launch {
                    val addr = placesService.getAddressFromCoordinates(lat, lng)
                    _currentLocationName.value = addr
                }
                searchInArea(lat, lng, currentCategory, forceRefresh = true)
            }
            if (uid.isNotBlank()) {
                viewModelScope.launch {
                    repository.updateUserLocationPreferences(
                        uid,
                        "device",
                        user?.manualAddress ?: "",
                        user?.manualLatitude ?: 0.0,
                        user?.manualLongitude ?: 0.0
                    )
                }
            }
        } else if (mode == "manual") {
            if (user != null && user.manualLatitude != 0.0 && user.manualLongitude != 0.0) {
                _userLatitude.value = user.manualLatitude
                _userLongitude.value = user.manualLongitude
                _currentLocationName.value = user.manualAddress.ifBlank { "Localização manual" }
                searchInArea(user.manualLatitude, user.manualLongitude, currentCategory, forceRefresh = true)
            }
            if (uid.isNotBlank()) {
                viewModelScope.launch {
                    repository.updateUserLocationPreferences(
                        uid,
                        "manual",
                        _currentLocationName.value,
                        _userLatitude.value ?: 0.0,
                        _userLongitude.value ?: 0.0
                    )
                }
            }
        }
    }

    fun setManualLocation(address: String, latitude: Double, longitude: Double, onResult: (Boolean) -> Unit) {
        gpsTimeoutJob?.cancel()
        _locationError.value = null
        _locationMode.value = "manual"
        _userLatitude.value = latitude
        _userLongitude.value = longitude
        _currentLocationName.value = address
        val uid = activeUid()

        viewModelScope.launch {
            if (uid.isNotBlank()) {
                val res = repository.updateUserLocationPreferences(
                    userId = uid,
                    locationMode = "manual",
                    manualAddress = address,
                    manualLatitude = latitude,
                    manualLongitude = longitude
                )
                if (res.isSuccess) {
                    _currentUser.value = repository.getUser(uid)
                }
                onResult(res.isSuccess)
            } else {
                onResult(true)
            }
            searchInArea(latitude, longitude, currentCategory, forceRefresh = true)
        }
    }

    fun removeManualLocation(onResult: (Boolean) -> Unit) {
        val uid = activeUid()
        viewModelScope.launch {
            if (uid.isNotBlank()) {
                val res = repository.removeManualLocation(uid)
                if (res.isSuccess) {
                    _currentUser.value = repository.getUser(uid)
                    _locationMode.value = "device"
                    lastSearchedLat = null
                    lastSearchedLng = null
                    cachedCenterLat = null
                    cachedCenterLng = null
                    _userLatitude.value = null
                    _userLongitude.value = null
                    _currentLocationName.value = "Aguardando sinal GPS..."
                    _establishments.value = emptyList()
                    onResult(true)
                } else {
                    onResult(false)
                }
            } else {
                _locationMode.value = "device"
                onResult(true)
            }
        }
    }

    fun setSearchRadius(meters: Int) {
        _searchRadiusMeters.value = meters
        val lat = lastSearchedLat ?: _userLatitude.value
        val lng = lastSearchedLng ?: _userLongitude.value
        if (lat != null && lng != null) {
            if (canReuseCachedResults(lat, lng, meters, currentCategory)) {
                _establishments.value = SaudeDomainUtils.filterAndSortByRadius(
                    cachedRawResults,
                    lat,
                    lng,
                    meters,
                    currentCategory
                )
            } else {
                searchInArea(lat, lng, currentCategory, forceRefresh = true)
            }
        }
    }

    private fun canReuseCachedResults(
        lat: Double,
        lng: Double,
        radiusMeters: Int,
        category: String
    ): Boolean {
        if (_placesSearchError.value != null) return false
        val cLat = cachedCenterLat ?: return false
        val cLng = cachedCenterLng ?: return false
        val sameArea = SaudeDomainUtils.haversineDistanceMeters(lat, lng, cLat, cLng) < 250.0
        val sameCategory = cachedCategory == category
        val withinCachedRadius = radiusMeters <= cachedRadiusMeters
        return sameArea && sameCategory && withinCachedRadius && cachedRawResults.isNotEmpty()
    }

    fun searchInArea(
        latitude: Double,
        longitude: Double,
        category: String = currentCategory,
        forceRefresh: Boolean = false
    ) {
        currentCategory = category
        val radiusMeters = _searchRadiusMeters.value

        if (category == "Favoritos") {
            loadFavoritesForLocation(latitude, longitude)
            return
        }

        if (!forceRefresh && canReuseCachedResults(latitude, longitude, radiusMeters, category)) {
            lastSearchedLat = latitude
            lastSearchedLng = longitude
            _establishments.value = SaudeDomainUtils.filterAndSortByRadius(
                cachedRawResults,
                latitude,
                longitude,
                radiusMeters,
                category
            )
            return
        }

        val movedFar = lastSearchedLat == null || lastSearchedLng == null ||
            SaudeDomainUtils.haversineDistanceMeters(lastSearchedLat!!, lastSearchedLng!!, latitude, longitude) > 1500.0

        lastSearchedLat = latitude
        lastSearchedLng = longitude

        // Clear markers immediately only when moving to a distant location so same-area filter/radius changes never flash
        if (movedFar) {
            _establishments.value = emptyList()
        }

        val mySeq = ++activeSearchSeq
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            _isLoadingPlaces.value = true
            _placesSearchError.value = null
            try {
                val outcome = placesService.searchNearbyPlaces(
                    latitude = latitude,
                    longitude = longitude,
                    radiusMeters = radiusMeters,
                    category = category
                )
                if (mySeq != activeSearchSeq) return@launch

                outcome.establishments.forEach { knownEstablishmentsById[it.id] = it }

                if (outcome.error == null) {
                    cachedCenterLat = latitude
                    cachedCenterLng = longitude
                    cachedRadiusMeters = radiusMeters
                    cachedCategory = category
                    cachedRawResults = outcome.establishments
                } else {
                    cachedRawResults = emptyList()
                }

                _establishments.value = SaudeDomainUtils.filterAndSortByRadius(
                    outcome.establishments,
                    latitude,
                    longitude,
                    radiusMeters,
                    category
                )
                _placesSearchError.value = outcome.error
                Log.d("MainViewModel", "searchInArea seq=$mySeq finished: ${_establishments.value.size} results, err=${outcome.error}")
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                if (mySeq == activeSearchSeq) {
                    _placesSearchError.value = SaudeDomainUtils.classifyPlacesFailure(rawMessage = e.localizedMessage)
                }
            } finally {
                if (mySeq == activeSearchSeq) {
                    _isLoadingPlaces.value = false
                }
            }
        }
    }

    private fun loadFavoritesForLocation(latitude: Double, longitude: Double) {
        val mySeq = ++activeSearchSeq
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            _isLoadingPlaces.value = true
            _placesSearchError.value = null
            try {
                val favIds = _currentUser.value?.favorites.orEmpty()
                val favList = mutableListOf<Establishment>()
                for (favId in favIds) {
                    val cached = knownEstablishmentsById[favId]
                    if (cached != null) {
                        favList.add(cached)
                    } else {
                        val fetched = placesService.fetchPlaceById(favId)
                        if (fetched != null) {
                            knownEstablishmentsById[fetched.id] = fetched
                            favList.add(fetched)
                        }
                    }
                }
                if (mySeq == activeSearchSeq) {
                    _establishments.value = favList.sortedBy { est ->
                        SaudeDomainUtils.haversineDistanceMeters(latitude, longitude, est.latitude, est.longitude)
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } finally {
                if (mySeq == activeSearchSeq) {
                    _isLoadingPlaces.value = false
                }
            }
        }
    }

    fun refreshNearbyEstablishments(category: String = currentCategory, forceRefresh: Boolean = false) {
        currentCategory = category
        val lat = lastSearchedLat ?: _userLatitude.value
        val lng = lastSearchedLng ?: _userLongitude.value
        if (lat == null || lng == null) {
            _establishments.value = emptyList()
            return
        }
        searchInArea(lat, lng, category, forceRefresh = forceRefresh)
    }

    suspend fun searchAddressSuggestions(query: String): List<AddressSuggestion> {
        return placesService.searchAddressSuggestions(query)
    }

    suspend fun getCoordinatesForSuggestion(suggestion: AddressSuggestion): LatLng? {
        return placesService.getCoordinatesForSuggestion(suggestion)
    }

    fun updateProfile(name: String, phone: String, address: String, onResult: (Boolean, String) -> Unit) {
        val uid = activeUid()
        viewModelScope.launch {
            if (uid.isBlank()) {
                onResult(false, "Sessão expirada. Faça login novamente.")
                return@launch
            }
            val res = repository.updateUserProfile(uid, name, phone, address)
            if (res.isSuccess) {
                _currentUser.value = repository.getUser(uid)
                onResult(true, "Perfil atualizado com sucesso!")
            } else {
                onResult(false, "Erro ao atualizar perfil.")
            }
        }
    }

    fun updatePreferences(darkMode: Boolean, notificationsEnabled: Boolean, textSizeLarge: Boolean, onResult: (Boolean) -> Unit) {
        val uid = activeUid()
        viewModelScope.launch {
            if (uid.isBlank()) return@launch
            val res = repository.updateUserPreferences(uid, darkMode, notificationsEnabled, textSizeLarge)
            if (res.isSuccess) {
                _currentUser.value = repository.getUser(uid)
                onResult(true)
            } else {
                onResult(false)
            }
        }
    }

    fun toggleFavorite(establishmentId: String) {
        val uid = activeUid()
        viewModelScope.launch {
            if (uid.isBlank()) return@launch
            val user = _currentUser.value ?: return@launch
            val res = repository.toggleFavorite(uid, user.favorites, establishmentId)
            if (res.isSuccess) {
                _currentUser.value = user.copy(favorites = res.getOrDefault(user.favorites))
            }
        }
    }

    fun addToCart(medicament: Medicament) {
        val current = _cart.value.toMutableList()
        val index = current.indexOfFirst { it.medicament.id == medicament.id }
        if (index >= 0) {
            val item = current[index]
            current[index] = item.copy(quantity = item.quantity + 1)
        } else {
            current.add(CartItem(medicament, 1))
        }
        _cart.value = current
    }

    fun removeFromCart(medicamentId: String) {
        val current = _cart.value.toMutableList()
        current.removeAll { it.medicament.id == medicamentId }
        _cart.value = current
    }

    fun clearCart() {
        _cart.value = emptyList()
    }

    fun bookAppointment(
        establishment: Establishment?,
        specialty: String,
        date: String,
        time: String,
        notes: String,
        onResult: (Boolean, String) -> Unit
    ) {
        val validation = SaudeDomainUtils.validateAppointmentInput(
            hasEstablishment = establishment != null,
            serviceType = specialty,
            dateStr = date,
            timeStr = time
        )
        if (!validation.isValid) {
            onResult(false, validation.errorMessage ?: "Dados inválidos para agendamento.")
            return
        }

        val uid = activeUid()
        if (uid.isBlank()) {
            onResult(false, "Você precisa estar autenticado para salvar um agendamento.")
            return
        }

        val selectedEst = establishment!!
        viewModelScope.launch {
            val user = _currentUser.value ?: repository.getUser(uid)
            val patientDisplayName = user?.name?.ifBlank {
                Firebase.auth.currentUser?.displayName ?: "Paciente"
            } ?: Firebase.auth.currentUser?.displayName ?: "Paciente"

            val appt = Appointment(
                patientUid = uid,
                patientName = patientDisplayName,
                establishmentId = selectedEst.id,
                establishmentName = selectedEst.name,
                establishmentAddress = selectedEst.address,
                specialty = specialty.trim(),
                date = date.trim(),
                time = time.trim(),
                notes = notes.trim(),
                status = "Agendado"
            )
            val result = repository.createAppointment(appt)
            if (result.isSuccess) {
                _selectedEstablishmentForBooking.value = null
                onResult(
                    true,
                    "Solicitação registrada no SaúdePerto com status Agendado. Este registro organiza seu atendimento no app e não confirma vaga automaticamente no sistema da unidade."
                )
            } else {
                onResult(false, result.exceptionOrNull()?.localizedMessage ?: "Erro ao registrar agendamento.")
            }
        }
    }

    fun cancelAppointment(appointmentId: String, onResult: (Boolean) -> Unit) {
        viewModelScope.launch {
            val res = repository.updateAppointmentStatus(appointmentId, "Cancelado")
            onResult(res.isSuccess)
        }
    }

    fun completeAppointment(appointmentId: String, onResult: (Boolean) -> Unit) {
        viewModelScope.launch {
            val res = repository.updateAppointmentStatus(appointmentId, "Concluído")
            onResult(res.isSuccess)
        }
    }

    fun confirmAppointment(appointmentId: String, onResult: (Boolean) -> Unit) {
        viewModelScope.launch {
            val res = repository.updateAppointmentStatus(appointmentId, "Agendado")
            onResult(res.isSuccess)
        }
    }

    fun checkoutOrder(establishmentId: String, fulfillmentType: String, deliveryAddress: String, onResult: (Boolean, String) -> Unit) {
        val uid = activeUid()
        viewModelScope.launch {
            if (uid.isBlank()) {
                onResult(false, "Usuário não autenticado.")
                return@launch
            }
            val items = _cart.value
            if (items.isEmpty()) {
                onResult(false, "Carrinho vazio.")
                return@launch
            }
            val totalPrice = items.sumOf { it.medicament.price * it.quantity }
            val summary = items.joinToString(", ") { "${it.quantity}x ${it.medicament.name}" }
            val user = _currentUser.value

            val order = Order(
                patientUid = uid,
                patientName = user?.name ?: "Paciente",
                establishmentId = establishmentId,
                itemsSummary = summary,
                totalPrice = totalPrice,
                fulfillmentType = fulfillmentType,
                deliveryAddress = deliveryAddress,
                status = "solicitado"
            )

            val res = repository.createOrder(order)
            if (res.isSuccess) {
                clearCart()
                onResult(true, "Pedido realizado com sucesso!")
            } else {
                onResult(false, "Erro ao enviar pedido.")
            }
        }
    }

    fun saveMedicament(medicament: Medicament, onResult: (Boolean) -> Unit) {
        viewModelScope.launch {
            val res = repository.saveMedicament(medicament)
            onResult(res.isSuccess)
        }
    }

    private fun calculateDistance(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val results = FloatArray(1)
        Location.distanceBetween(lat1, lon1, lat2, lon2, results)
        return (results[0] / 1000.0)
    }
}
