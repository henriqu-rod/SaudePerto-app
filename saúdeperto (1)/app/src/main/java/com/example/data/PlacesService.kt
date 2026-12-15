package com.example.data

import android.content.Context
import android.content.pm.PackageManager
import android.location.Address
import android.location.Geocoder
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.util.Log
import com.example.R
import com.google.android.gms.maps.model.LatLng
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.URLEncoder
import java.net.UnknownHostException
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException
import kotlin.math.cos

data class AddressSuggestion(
    val placeId: String,
    val primaryText: String,
    val secondaryText: String,
    val fullText: String,
    val latitude: Double? = null,
    val longitude: Double? = null
)

class PlacesService(private val context: Context) {

    private val apiKey: String = try {
        context.getString(R.string.maps_api_key).trim()
    } catch (_: Exception) {
        ""
    }

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .build()

    private val overpassHttpClient = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()

    private fun hasValidApiKey(): Boolean {
        return apiKey.isNotBlank() &&
            !apiKey.equals("YOUR_MAPS_API_KEY", ignoreCase = true) &&
            !apiKey.contains("PLACEHOLDER", ignoreCase = true)
    }

    private fun isNetworkAvailable(): Boolean {
        return try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return true
            val network = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(network) ?: return false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        } catch (_: Exception) {
            true
        }
    }

    private fun getPackageCertificateSHA1(): String {
        try {
            val packageInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_SIGNATURES)
            }
            val signatures = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                packageInfo.signingInfo?.apkContentsSigners
            } else {
                @Suppress("DEPRECATION")
                packageInfo.signatures
            }
            if (!signatures.isNullOrEmpty()) {
                val md = MessageDigest.getInstance("SHA-1")
                val digest = md.digest(signatures[0].toByteArray())
                return digest.joinToString(":") { "%02X".format(it) }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Could not read package signature", e)
        }
        return ""
    }

    private fun classifyNetworkException(e: Exception, serviceName: String): PlacesSearchError {
        val online = isNetworkAvailable()
        Log.w(TAG, "$serviceName exception (online=$online): ${e::class.java.simpleName} - ${e.message}")
        if (!online) {
            return PlacesSearchError.NoInternet
        }
        return when (e) {
            is SocketTimeoutException, is InterruptedIOException -> PlacesSearchError.ServerTimeout(
                "$serviceName não respondeu dentro do tempo limite."
            )
            is SSLException -> PlacesSearchError.ServerConnectionError(
                "Erro de certificado/SSL ao conectar com $serviceName (${e.localizedMessage ?: "SSL"})."
            )
            is UnknownHostException -> PlacesSearchError.ServerConnectionError(
                "Não foi possível resolver o endereço de $serviceName. Verifique DNS ou firewall da rede."
            )
            is ConnectException -> PlacesSearchError.ServerConnectionError(
                "Conexão recusada ou bloqueada ao acessar $serviceName."
            )
            else -> SaudeDomainUtils.classifyPlacesFailure(
                rawMessage = e.localizedMessage ?: e::class.java.simpleName,
                isDeviceOnline = true
            )
        }
    }

    suspend fun getAddressFromCoordinates(latitude: Double, longitude: Double): String = withContext(Dispatchers.IO) {
        try {
            val geocoder = Geocoder(context, Locale("pt", "BR"))
            @Suppress("DEPRECATION")
            val addresses = geocoder.getFromLocation(latitude, longitude, 1)
            if (!addresses.isNullOrEmpty()) {
                val formatted = formatAddress(addresses[0])
                if (formatted.isNotBlank()) return@withContext formatted
            }
        } catch (e: Exception) {
            Log.w(TAG, "Geocoder reverse lookup failed, trying Photon reverse", e)
        }

        val photonReverse = fetchPhotonReverseLabel(latitude, longitude)
        if (!photonReverse.isNullOrBlank()) {
            return@withContext photonReverse
        }

        return@withContext "Lat: %.4f, Lng: %.4f".format(Locale.US, latitude, longitude)
    }

    suspend fun getCityFromCoordinates(latitude: Double, longitude: Double): String = withContext(Dispatchers.IO) {
        try {
            val geocoder = Geocoder(context, Locale("pt", "BR"))
            @Suppress("DEPRECATION")
            val addresses = geocoder.getFromLocation(latitude, longitude, 1)
            if (!addresses.isNullOrEmpty()) {
                val addr = addresses[0]
                val city = addr.locality ?: addr.subAdminArea ?: ""
                val state = addr.adminArea ?: ""
                if (city.isNotBlank() && state.isNotBlank()) return@withContext "$city - $state"
                if (city.isNotBlank()) return@withContext city
            }
        } catch (e: Exception) {
            Log.w(TAG, "Could not get city from Geocoder, trying Photon reverse", e)
        }

        return@withContext fetchPhotonReverseCity(latitude, longitude) ?: ""
    }

    private fun fetchPhotonReverseLabel(latitude: Double, longitude: Double): String? {
        return try {
            val url = "https://photon.komoot.io/reverse?lat=$latitude&lon=$longitude"
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", USER_AGENT)
                .get()
                .build()
            httpClient.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val body = resp.body?.string() ?: return null
                val root = JSONObject(body)
                val features = root.optJSONArray("features") ?: return null
                if (features.length() == 0) return null
                val props = features.getJSONObject(0).optJSONObject("properties") ?: return null
                formatPhotonAddress(props).ifBlank { props.optString("name").ifBlank { null } }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Photon reverse label failed", e)
            null
        }
    }

    private fun fetchPhotonReverseCity(latitude: Double, longitude: Double): String? {
        return try {
            val url = "https://photon.komoot.io/reverse?lat=$latitude&lon=$longitude"
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", USER_AGENT)
                .get()
                .build()
            httpClient.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val body = resp.body?.string() ?: return null
                val root = JSONObject(body)
                val features = root.optJSONArray("features") ?: return null
                if (features.length() == 0) return null
                val props = features.getJSONObject(0).optJSONObject("properties") ?: return null
                val city = props.optString("city").ifBlank { props.optString("county") }
                val state = props.optString("state")
                when {
                    city.isNotBlank() && state.isNotBlank() -> "$city - $state"
                    city.isNotBlank() -> city
                    else -> null
                }
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun formatAddress(addr: Address): String {
        val thoroughfare = addr.thoroughfare ?: ""
        val subThoroughfare = addr.subThoroughfare ?: ""
        val subLocality = addr.subLocality ?: ""
        val locality = addr.locality ?: addr.subAdminArea ?: ""
        val adminArea = addr.adminArea ?: ""

        val streetPart = if (thoroughfare.isNotBlank()) {
            if (subThoroughfare.isNotBlank()) "$thoroughfare, $subThoroughfare" else thoroughfare
        } else ""

        val parts = listOf(streetPart, subLocality, locality, adminArea).filter { it.isNotBlank() }
        return if (parts.isNotEmpty()) parts.joinToString(" - ") else addr.getAddressLine(0) ?: ""
    }

    suspend fun searchAddressSuggestions(query: String): List<AddressSuggestion> = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        if (trimmed.length < 3) return@withContext emptyList()

        // 1. Primary: Google Places API (New) Autocomplete REST
        if (hasValidApiKey()) {
            try {
                val payload = JSONObject().apply {
                    put("input", trimmed)
                    put("includedRegionCodes", JSONArray(listOf("BR")))
                    put("languageCode", "pt-BR")
                }.toString()
                val req = Request.Builder()
                    .url("https://places.googleapis.com/v1/places:autocomplete")
                    .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
                    .addHeader("Content-Type", "application/json")
                    .addHeader("X-Goog-Api-Key", apiKey)
                    .build()
                httpClient.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) {
                        val body = resp.body?.string().orEmpty()
                        val suggestions = JSONObject(body).optJSONArray("suggestions")
                        val list = mutableListOf<AddressSuggestion>()
                        if (suggestions != null) {
                            for (i in 0 until suggestions.length()) {
                                val pred = suggestions.optJSONObject(i)?.optJSONObject("placePrediction") ?: continue
                                val placeId = pred.optString("placeId")
                                val structured = pred.optJSONObject("structuredFormat")
                                val primary = structured?.optJSONObject("mainText")?.optString("text").orEmpty()
                                val secondary = structured?.optJSONObject("secondaryText")?.optString("text").orEmpty()
                                val full = pred.optJSONObject("text")?.optString("text").orEmpty()
                                    .ifBlank { listOf(primary, secondary).filter { it.isNotBlank() }.joinToString(" - ") }
                                if (placeId.isNotBlank() && full.isNotBlank()) {
                                    list.add(
                                        AddressSuggestion(
                                            placeId = placeId,
                                            primaryText = primary.ifBlank { full },
                                            secondaryText = secondary,
                                            fullText = full
                                        )
                                    )
                                }
                            }
                        }
                        if (list.isNotEmpty()) return@withContext list
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "Places New autocomplete fallback to Photon", e)
            }
        }

        // 2. Fallback: Photon OpenStreetMap address autocomplete
        val results = mutableListOf<AddressSuggestion>()
        try {
            val encoded = URLEncoder.encode(trimmed, "UTF-8")
            val url = "https://photon.komoot.io/api/?q=$encoded&limit=6&lat=-14.2350&lon=-51.9253"
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", USER_AGENT)
                .get()
                .build()

            httpClient.newCall(request).execute().use { resp ->
                if (resp.isSuccessful) {
                    val body = resp.body?.string().orEmpty()
                    if (body.isNotBlank()) {
                        val root = JSONObject(body)
                        val features = root.optJSONArray("features")
                        if (features != null) {
                            for (i in 0 until features.length()) {
                                val f = features.getJSONObject(i)
                                val coords = f.optJSONObject("geometry")?.optJSONArray("coordinates") ?: continue
                                val lon = coords.optDouble(0, Double.NaN)
                                val lat = coords.optDouble(1, Double.NaN)
                                if (lat.isNaN() || lon.isNaN()) continue
                                val props = f.optJSONObject("properties") ?: continue

                                val name = props.optString("name").trim()
                                val street = props.optString("street").trim()
                                val number = props.optString("housenumber").trim()
                                val district = props.optString("district").ifBlank { props.optString("suburb") }.trim()
                                val city = props.optString("city").ifBlank { props.optString("county") }.trim()
                                val state = props.optString("state").trim()
                                val country = props.optString("country").trim()

                                val primary = when {
                                    name.isNotBlank() -> name
                                    street.isNotBlank() && number.isNotBlank() -> "$street, $number"
                                    street.isNotBlank() -> street
                                    city.isNotBlank() -> city
                                    else -> trimmed
                                }
                                val secondary = listOfNotNull(
                                    if (street.isNotBlank() && name.isNotBlank()) street else null,
                                    district.ifBlank { null },
                                    city.ifBlank { null },
                                    state.ifBlank { null },
                                    country.ifBlank { null }
                                ).distinct().joinToString(", ")

                                val fullText = if (secondary.isNotBlank() && !secondary.equals(primary, ignoreCase = true)) {
                                    "$primary - $secondary"
                                } else {
                                    primary
                                }

                                val osmId = props.optLong("osm_id", i.toLong())
                                val osmType = props.optString("osm_type", "N")
                                results.add(
                                    AddressSuggestion(
                                        placeId = "photon_${osmType}_$osmId",
                                        primaryText = primary,
                                        secondaryText = secondary,
                                        fullText = fullText,
                                        latitude = lat,
                                        longitude = lon
                                    )
                                )
                            }
                        }
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Photon autocomplete failed, trying Geocoder", e)
        }

        if (results.isNotEmpty()) {
            return@withContext results.distinctBy { "${it.fullText}_${it.latitude}" }
        }

        // 3. Fallback: Android Geocoder
        try {
            val geocoder = Geocoder(context, Locale("pt", "BR"))
            @Suppress("DEPRECATION")
            val addresses = geocoder.getFromLocationName(trimmed, 5)
            if (!addresses.isNullOrEmpty()) {
                for ((idx, addr) in addresses.withIndex()) {
                    val full = formatAddress(addr)
                    if (full.isBlank()) continue
                    results.add(
                        AddressSuggestion(
                            placeId = "geo_$idx",
                            primaryText = full.substringBefore("-").trim(),
                            secondaryText = full.substringAfter("-", "").trim(),
                            fullText = full,
                            latitude = if (addr.hasLatitude()) addr.latitude else null,
                            longitude = if (addr.hasLongitude()) addr.longitude else null
                        )
                    )
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Geocoder autocomplete fallback failed", e)
        }

        results
    }

    suspend fun getCoordinatesForSuggestion(suggestion: AddressSuggestion): LatLng? = withContext(Dispatchers.IO) {
        if (suggestion.latitude != null && suggestion.longitude != null) {
            return@withContext LatLng(suggestion.latitude, suggestion.longitude)
        }

        if (hasValidApiKey() && !suggestion.placeId.startsWith("geo_") && !suggestion.placeId.startsWith("photon_")) {
            try {
                val req = Request.Builder()
                    .url("https://places.googleapis.com/v1/places/${suggestion.placeId}")
                    .addHeader("X-Goog-Api-Key", apiKey)
                    .addHeader("X-Goog-FieldMask", "id,location")
                    .get()
                    .build()
                httpClient.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) {
                        val loc = JSONObject(resp.body?.string().orEmpty()).optJSONObject("location")
                        if (loc != null) {
                            return@withContext LatLng(loc.optDouble("latitude"), loc.optDouble("longitude"))
                        }
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "Places New getPlace coords fallback to Geocoder", e)
            }
        }

        try {
            val geocoder = Geocoder(context, Locale("pt", "BR"))
            @Suppress("DEPRECATION")
            val list = geocoder.getFromLocationName(suggestion.fullText, 1)
            if (!list.isNullOrEmpty()) {
                return@withContext LatLng(list[0].latitude, list[0].longitude)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Geocoder coordinate resolution failed", e)
        }
        null
    }

    suspend fun fetchPlaceById(establishmentId: String): Establishment? = withContext(Dispatchers.IO) {
        val cleaned = establishmentId.removePrefix("place_").trim()
        if (cleaned.isBlank() || cleaned.startsWith("geo_")) return@withContext null

        val osmMatch = Regex("^osm_(node|way|relation)_(\\d+)$").matchEntire(cleaned)
        if (osmMatch != null) {
            val osmKind = osmMatch.groupValues[1]
            val osmNumId = osmMatch.groupValues[2]
            val ql = "[out:json][timeout:8];$osmKind($osmNumId);out center tags;"
            for (mirrorUrl in OVERPASS_MIRRORS) {
                try {
                    val request = Request.Builder()
                        .url(mirrorUrl)
                        .post("data=${URLEncoder.encode(ql, "UTF-8")}".toRequestBody("application/x-www-form-urlencoded".toMediaType()))
                        .header("User-Agent", USER_AGENT)
                        .build()
                    overpassHttpClient.newCall(request).execute().use { resp ->
                        if (resp.isSuccessful) {
                            val body = resp.body?.string().orEmpty()
                            if (body.trimStart().startsWith("{")) {
                                val parsed = parseOverpassResponse(body, categoryFilter = "Todos")
                                if (parsed.isNotEmpty()) return@withContext parsed.first()
                            }
                        }
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "fetchPlaceById failed on $mirrorUrl for $cleaned", e)
                }
            }
            return@withContext null
        }

        if (hasValidApiKey()) {
            try {
                val req = Request.Builder()
                    .url("https://places.googleapis.com/v1/places/$cleaned?languageCode=pt-BR")
                    .addHeader("X-Goog-Api-Key", apiKey)
                    .addHeader(
                        "X-Goog-FieldMask",
                        "id,displayName,formattedAddress,location,rating,currentOpeningHours,primaryType,types,nationalPhoneNumber"
                    )
                    .get()
                    .build()
                httpClient.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) {
                        val obj = JSONObject(resp.body?.string().orEmpty())
                        return@withContext parseSingleGooglePlace(obj, "Todos")
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "Google Places fetchPlaceById failed for $cleaned", e)
            }
        }
        null
    }

    suspend fun searchNearbyPlaces(
        latitude: Double,
        longitude: Double,
        radiusMeters: Int = SaudeDomainUtils.DEFAULT_RADIUS_METERS,
        category: String = "Todos"
    ): PlacesSearchOutcome = withContext(Dispatchers.IO) {
        if (!isNetworkAvailable()) {
            Log.w(TAG, "Device reports no active internet capability")
            return@withContext PlacesSearchOutcome(emptyList(), PlacesSearchError.NoInternet)
        }

        val collected = mutableListOf<Establishment>()
        val errors = mutableListOf<PlacesSearchError>()
        var hadAnySuccessfulCall = false

        // Tier 1: Google Places API (New) REST (fast, official Google Maps POIs when enabled & billed)
        if (hasValidApiKey()) {
            val certSha1 = getPackageCertificateSHA1()
            val googleOutcome = queryPlacesApiNewRest(latitude, longitude, radiusMeters, category, certSha1)
            if (googleOutcome.establishments.isNotEmpty()) {
                collected.addAll(googleOutcome.establishments)
                hadAnySuccessfulCall = true
            } else if (googleOutcome.error == null) {
                hadAnySuccessfulCall = true
            }
            googleOutcome.error?.let { errors.add(it) }
            Log.d(
                TAG,
                "Tier 1 Google Places API (New): count=${googleOutcome.establishments.size}, error=${googleOutcome.error}"
            )
        } else {
            errors.add(PlacesSearchError.ApiKeyMissing)
            Log.w(TAG, "Google Maps/Places API key missing or placeholder in strings.xml")
        }

        // Tier 2: OpenStreetMap (Photon + Overpass) if Tier 1 failed or returned sparse/empty results
        if (collected.isEmpty()) {
            val osmOutcome = queryOsmPhotonAndOverpass(latitude, longitude, radiusMeters, category)
            if (osmOutcome.establishments.isNotEmpty()) {
                collected.addAll(osmOutcome.establishments)
                hadAnySuccessfulCall = true
            } else if (osmOutcome.error == null) {
                hadAnySuccessfulCall = true
            }
            osmOutcome.error?.let { errors.add(it) }
            Log.d(
                TAG,
                "Tier 2 OSM (Photon+Overpass): count=${osmOutcome.establishments.size}, error=${osmOutcome.error}"
            )
        }

        val finalEstablishments = SaudeDomainUtils.filterAndSortByRadius(
            establishments = collected,
            centerLat = latitude,
            centerLng = longitude,
            radiusMeters = radiusMeters,
            categoryFilter = category
        )

        val finalError = if (!hadAnySuccessfulCall && finalEstablishments.isEmpty()) {
            prioritizeError(errors) ?: PlacesSearchError.UnknownError()
        } else {
            null
        }

        PlacesSearchOutcome(
            establishments = finalEstablishments,
            error = finalError
        )
    }

    private suspend fun queryPlacesApiNewRest(
        latitude: Double,
        longitude: Double,
        radiusMeters: Int,
        category: String,
        certSha1: String
    ): PlacesSearchOutcome = coroutineScope {
        val jsonMediaType = "application/json; charset=utf-8".toMediaType()
        val typeGroups = buildGoogleTypeGroupsForCategory(category)
        val textQueries = buildGoogleTextQueriesForCategory(category)
        val searchCenters = SaudeDomainUtils.generateSearchCenters(latitude, longitude, radiusMeters)
        val (swLat, swLng, neLat, neLng) = computeBoundingCoordinates(latitude, longitude, radiusMeters)

        val nearbyJobs = searchCenters.flatMap { (centerPair, subRadius) ->
            val clampedSubRadius = subRadius.toDouble().coerceIn(100.0, 50000.0)
            typeGroups.map { includedTypes ->
                async {
                    val payload = JSONObject().apply {
                        put("includedTypes", JSONArray(includedTypes))
                        put("maxResultCount", 20)
                        put("rankPreference", "DISTANCE")
                        put("regionCode", "BR")
                        put("languageCode", "pt-BR")
                        put("locationRestriction", JSONObject().apply {
                            put("circle", JSONObject().apply {
                                put("center", JSONObject().apply {
                                    put("latitude", centerPair.first)
                                    put("longitude", centerPair.second)
                                })
                                put("radius", clampedSubRadius)
                            })
                        })
                    }
                    executeGoogleRestCall(
                        url = "https://places.googleapis.com/v1/places:searchNearby",
                        payload = payload.toString(),
                        jsonMediaType = jsonMediaType,
                        certSha1 = certSha1,
                        categoryFilter = category
                    )
                }
            }
        }

        val textJobs = textQueries.map { textQuery ->
            async {
                val payload = JSONObject().apply {
                    put("textQuery", textQuery)
                    put("languageCode", "pt-BR")
                    put("regionCode", "BR")
                    put("maxResultCount", 20)
                    put("rankPreference", "DISTANCE")
                    put("locationRestriction", JSONObject().apply {
                        put("rectangle", JSONObject().apply {
                            put("low", JSONObject().apply {
                                put("latitude", swLat)
                                put("longitude", swLng)
                            })
                            put("high", JSONObject().apply {
                                put("latitude", neLat)
                                put("longitude", neLng)
                            })
                        })
                    })
                }
                executeGoogleRestCall(
                    url = "https://places.googleapis.com/v1/places:searchText",
                    payload = payload.toString(),
                    jsonMediaType = jsonMediaType,
                    certSha1 = certSha1,
                    categoryFilter = category
                )
            }
        }

        val allBatches = nearbyJobs.awaitAll() + textJobs.awaitAll()
        val places = allBatches.flatMap { it.places }
        val anySucceeded = allBatches.any { it.succeeded }
        val batchError = if (anySucceeded) null else prioritizeError(allBatches.mapNotNull { it.error })

        PlacesSearchOutcome(places, batchError)
    }

    private fun executeGoogleRestCall(
        url: String,
        payload: String,
        jsonMediaType: okhttp3.MediaType,
        certSha1: String,
        categoryFilter: String
    ): BatchOutcome {
        return try {
            var response = performGoogleHttpPost(url, payload, jsonMediaType, certSha1)
            if (response.code == 403 && certSha1.isNotBlank()) {
                response.close()
                response = performGoogleHttpPost(url, payload, jsonMediaType, "")
            }

            val code = response.code
            val bodyStr = response.body?.string().orEmpty()
            response.close()

            if (code in 200..299 && bodyStr.isNotBlank()) {
                val parsed = parsePlacesApiNewResponse(bodyStr, categoryFilter)
                BatchOutcome(parsed, error = null, succeeded = true)
            } else if (code in 200..299) {
                BatchOutcome(emptyList(), error = null, succeeded = true)
            } else {
                val parsedErr = extractGoogleApiErrorMessage(bodyStr)
                Log.w(TAG, "Places API (New) HTTP $code: $parsedErr")
                BatchOutcome(
                    places = emptyList(),
                    error = SaudeDomainUtils.classifyPlacesFailure(
                        httpCode = code,
                        rawMessage = parsedErr,
                        isDeviceOnline = isNetworkAvailable()
                    ),
                    succeeded = false
                )
            }
        } catch (e: Exception) {
            BatchOutcome(emptyList(), classifyNetworkException(e, "Google Places API"), succeeded = false)
        }
    }

    private fun performGoogleHttpPost(
        url: String,
        jsonPayload: String,
        jsonMediaType: okhttp3.MediaType,
        certSha1: String
    ): okhttp3.Response {
        val requestBuilder = Request.Builder()
            .url(url)
            .post(jsonPayload.toRequestBody(jsonMediaType))
            .addHeader("Content-Type", "application/json")
            .addHeader("X-Goog-Api-Key", apiKey)
            .addHeader(
                "X-Goog-FieldMask",
                "places.id,places.displayName,places.formattedAddress,places.location,places.rating,places.currentOpeningHours,places.primaryType,places.types,places.nationalPhoneNumber"
            )

        if (certSha1.isNotBlank()) {
            requestBuilder.addHeader("X-Android-Package", context.packageName)
            requestBuilder.addHeader("X-Android-Cert", certSha1.replace(":", ""))
        }

        return httpClient.newCall(requestBuilder.build()).execute()
    }

    private suspend fun queryOsmPhotonAndOverpass(
        latitude: Double,
        longitude: Double,
        radiusMeters: Int,
        category: String
    ): PlacesSearchOutcome = coroutineScope {
        val (swLat, swLng, neLat, neLng) = computeBoundingCoordinates(latitude, longitude, (radiusMeters * 1.04).toInt())

        val overpassDeferred = async {
            queryOverpassWithMirrors(swLat, swLng, neLat, neLng, category)
        }
        val photonDeferred = async {
            queryPhotonBounded(latitude, longitude, swLat, swLng, neLat, neLng, radiusMeters, category)
        }

        val photonRes = photonDeferred.await()
        val overpassRes = withTimeoutOrNull(if (photonRes.succeeded && photonRes.places.isNotEmpty()) 5000L else 12000L) {
            overpassDeferred.await()
        } ?: BatchOutcome(
            places = emptyList(),
            error = PlacesSearchError.ServerTimeout("Servidor Overpass demorou para responder."),
            succeeded = false
        )

        val combined = overpassRes.places + photonRes.places
        val anySucceeded = overpassRes.succeeded || photonRes.succeeded
        val err = if (anySucceeded) null else prioritizeError(listOfNotNull(photonRes.error, overpassRes.error))

        PlacesSearchOutcome(combined, err)
    }

    private fun queryOverpassWithMirrors(
        swLat: Double,
        swLng: Double,
        neLat: Double,
        neLng: Double,
        category: String
    ): BatchOutcome {
        val ql = buildOverpassQuery(swLat, swLng, neLat, neLng, category)
        val errors = mutableListOf<PlacesSearchError>()

        for (mirrorUrl in OVERPASS_MIRRORS) {
            try {
                val formBody = "data=${URLEncoder.encode(ql, "UTF-8")}"
                    .toRequestBody("application/x-www-form-urlencoded; charset=UTF-8".toMediaType())

                val request = Request.Builder()
                    .url(mirrorUrl)
                    .post(formBody)
                    .header("User-Agent", USER_AGENT)
                    .build()

                overpassHttpClient.newCall(request).execute().use { response ->
                    val code = response.code
                    val bodyStr = response.body?.string().orEmpty()
                    if (code in 200..299 && bodyStr.trimStart().startsWith("{")) {
                        val parsed = parseOverpassResponse(bodyStr, category)
                        Log.d(TAG, "Overpass mirror $mirrorUrl succeeded with ${parsed.size} items")
                        return BatchOutcome(parsed, error = null, succeeded = true)
                    } else if (code == 429) {
                        Log.w(TAG, "Overpass mirror $mirrorUrl rate-limited (429)")
                        errors.add(PlacesSearchError.QuotaExceeded)
                    } else {
                        Log.w(TAG, "Overpass mirror $mirrorUrl returned HTTP $code")
                        errors.add(
                            SaudeDomainUtils.classifyPlacesFailure(
                                httpCode = code,
                                rawMessage = "Servidor Overpass retornou HTTP $code.",
                                isDeviceOnline = isNetworkAvailable()
                            )
                        )
                    }
                }
            } catch (e: Exception) {
                errors.add(classifyNetworkException(e, "Overpass ($mirrorUrl)"))
            }
        }

        return BatchOutcome(
            places = emptyList(),
            error = prioritizeError(errors) ?: PlacesSearchError.UnknownError(),
            succeeded = false
        )
    }

    private suspend fun queryPhotonBounded(
        centerLat: Double,
        centerLng: Double,
        swLat: Double,
        swLng: Double,
        neLat: Double,
        neLng: Double,
        radiusMeters: Int,
        category: String
    ): BatchOutcome {
        val queries = buildPhotonQueriesForCategory(category)
        val collected = mutableListOf<Establishment>()
        val errors = mutableListOf<PlacesSearchError>()
        var anySucceeded = false

        val centers = if (radiusMeters >= 15000 && queries.size <= 3) {
            listOf(centerLat to centerLng) +
                SaudeDomainUtils.generateSearchCenters(centerLat, centerLng, radiusMeters).drop(1).take(2).map { it.first }
        } else {
            listOf(centerLat to centerLng)
        }

        for (c in centers) {
            for (q in queries) {
                val batch = executeSinglePhotonQuery(
                    query = q,
                    biasLat = c.first,
                    biasLon = c.second,
                    swLat = swLat,
                    swLng = swLng,
                    neLat = neLat,
                    neLng = neLng,
                    categoryFilter = category
                )
                if (batch.succeeded) {
                    anySucceeded = true
                    collected.addAll(batch.places)
                } else {
                    batch.error?.let { errors.add(it) }
                }
                delay(100)
            }
        }

        return BatchOutcome(
            places = collected,
            error = if (anySucceeded) null else prioritizeError(errors),
            succeeded = anySucceeded
        )
    }

    private suspend fun executeSinglePhotonQuery(
        query: String,
        biasLat: Double,
        biasLon: Double,
        swLat: Double,
        swLng: Double,
        neLat: Double,
        neLng: Double,
        categoryFilter: String
    ): BatchOutcome {
        val encodedQ = URLEncoder.encode(query, "UTF-8")
        val bboxParam = String.format(Locale.US, "%.5f,%.5f,%.5f,%.5f", swLng, swLat, neLng, neLat)
        val url = String.format(
            Locale.US,
            "https://photon.komoot.io/api/?q=%s&lat=%.5f&lon=%.5f&bbox=%s&limit=20",
            encodedQ, biasLat, biasLon, bboxParam
        )

        var lastError: PlacesSearchError? = null
        repeat(2) { attempt ->
            try {
                val request = Request.Builder()
                    .url(url)
                    .header("User-Agent", USER_AGENT)
                    .get()
                    .build()

                httpClient.newCall(request).execute().use { resp ->
                    val code = resp.code
                    val body = resp.body?.string().orEmpty()
                    if (code in 200..299 && body.isNotBlank()) {
                        val parsed = parsePhotonResponse(body, categoryFilter)
                        return BatchOutcome(parsed, error = null, succeeded = true)
                    } else if (code == 429 || code == 503) {
                        Log.w(TAG, "Photon HTTP $code for query='$query' (attempt=${attempt + 1})")
                        lastError = PlacesSearchError.QuotaExceeded
                    } else {
                        Log.w(TAG, "Photon HTTP $code for query='$query'")
                        lastError = SaudeDomainUtils.classifyPlacesFailure(
                            httpCode = code,
                            rawMessage = "Photon retornou HTTP $code.",
                            isDeviceOnline = isNetworkAvailable()
                        )
                        return BatchOutcome(emptyList(), lastError, succeeded = false)
                    }
                }
            } catch (e: Exception) {
                lastError = classifyNetworkException(e, "Photon")
            }

            if (attempt == 0) {
                delay(300)
            }
        }

        return BatchOutcome(emptyList(), lastError, succeeded = false)
    }

    private fun buildGoogleTypeGroupsForCategory(category: String): List<List<String>> {
        return when (category) {
            "Hospitais" -> listOf(listOf("hospital"))
            "UPAs" -> listOf(listOf("hospital"))
            "UBS", "UBS & Postos" -> listOf(listOf("hospital", "medical_clinic", "doctor"))
            "Clínicas" -> listOf(listOf("medical_clinic", "doctor", "dental_clinic", "physiotherapist"))
            "Farmácias" -> listOf(listOf("pharmacy", "drugstore"))
            "Laboratórios" -> listOf(listOf("medical_lab"))
            else -> listOf(
                listOf("hospital"),
                listOf("pharmacy", "drugstore"),
                listOf("medical_clinic", "doctor"),
                listOf("dental_clinic", "physiotherapist"),
                listOf("medical_lab")
            )
        }
    }

    private fun buildGoogleTextQueriesForCategory(category: String): List<String> {
        return when (category) {
            "Hospitais" -> listOf("hospital", "hospital estadual regional maternidade")
            "UPAs" -> listOf("UPA unidade de pronto atendimento", "pronto atendimento medico")
            "UBS", "UBS & Postos" -> listOf("UBS unidade basica de saude", "posto de saude", "centro de saude")
            "Clínicas" -> listOf("clinica medica", "centro medico ambulatorio policlinica")
            "Farmácias" -> listOf("farmacia", "drogaria")
            "Laboratórios" -> listOf("laboratorio de analises clinicas", "laboratorio diagnostico")
            else -> listOf(
                "hospital pronto socorro",
                "UPA unidade de pronto atendimento",
                "UBS unidade basica de saude posto de saude",
                "clinica medica centro medico",
                "farmacia drogaria",
                "laboratorio analises clinicas"
            )
        }
    }

    private fun parsePlacesApiNewResponse(
        responseBody: String,
        categoryFilter: String
    ): List<Establishment> {
        val results = mutableListOf<Establishment>()
        try {
            val root = JSONObject(responseBody)
            val placesArray = root.optJSONArray("places") ?: return emptyList()
            for (i in 0 until placesArray.length()) {
                val placeObj = placesArray.getJSONObject(i)
                parseSingleGooglePlace(placeObj, categoryFilter)?.let { results.add(it) }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Error parsing Places API (New) response", e)
        }
        return results
    }

    private fun parseSingleGooglePlace(placeObj: JSONObject, categoryFilter: String): Establishment? {
        val id = placeObj.optString("id")
        val displayNameObj = placeObj.optJSONObject("displayName")
        val name = displayNameObj?.optString("text")?.ifBlank { null }
            ?: placeObj.optString("name")
        val address = placeObj.optString("formattedAddress")
        val locObj = placeObj.optJSONObject("location")
        val lat = locObj?.optDouble("latitude") ?: 0.0
        val lng = locObj?.optDouble("longitude") ?: 0.0
        if (lat == 0.0 && lng == 0.0) return null

        val primaryType = placeObj.optString("primaryType")
        val typesArray = placeObj.optJSONArray("types")
        val typesList = mutableListOf<String>()
        if (typesArray != null) {
            for (t in 0 until typesArray.length()) {
                typesList.add(typesArray.optString(t))
            }
        }

        val categoryLabel = determineCategoryFromGoogle(name, primaryType, typesList, categoryFilter)
        val rating = if (placeObj.has("rating")) placeObj.optDouble("rating") else 4.7
        val phone = placeObj.optString("nationalPhoneNumber", "")
        val hoursObj = placeObj.optJSONObject("currentOpeningHours")
        val openHours = if (hoursObj != null) {
            if (hoursObj.optBoolean("openNow")) "Aberto no momento" else "Fechado no momento"
        } else "Horário sob consulta"

        return Establishment(
            id = "place_$id",
            name = name.ifBlank { "Unidade de Saúde" },
            type = categoryLabel,
            address = address.ifBlank { "Endereço próximo" },
            latitude = lat,
            longitude = lng,
            phone = phone,
            rating = rating,
            openHours = openHours,
            specialties = listOf("Atendimento Geral", categoryLabel)
        )
    }

    private fun determineCategoryFromGoogle(
        name: String,
        primaryType: String,
        types: List<String>,
        filter: String
    ): String {
        val allText = "$name $primaryType ${types.joinToString(" ")}".lowercase(Locale.ROOT)
        return when {
            allText.contains("upa") || allText.contains("pronto atendimento") || allText.contains("pronto-atendimento") -> "UPA"
            allText.contains("hospital") || allText.contains("maternidade") || allText.contains("santa casa") -> "Hospital"
            allText.contains("ubs") || allText.contains("posto de saude") || allText.contains("posto de saúde") ||
                allText.contains("unidade basica") || allText.contains("unidade básica") ||
                allText.contains("centro de saude") || allText.contains("centro de saúde") ||
                allText.contains("estrategia saude") || allText.contains("esf") -> "UBS"
            allText.contains("farmacia") || allText.contains("farmácia") || allText.contains("drogaria") ||
                allText.contains("pharmacy") || allText.contains("drugstore") -> "Farmácia"
            allText.contains("laboratorio") || allText.contains("laboratório") ||
                allText.contains("medical_lab") || allText.contains("analises clinicas") -> "Laboratório"
            allText.contains("clinica") || allText.contains("clínica") || allText.contains("doctor") ||
                allText.contains("dental") || allText.contains("physiotherapist") ||
                allText.contains("consultorio") || allText.contains("policlinica") ||
                allText.contains("centro medico") || allText.contains("centro médico") -> "Clínica"
            filter != "Todos" && filter != "Favoritos" -> when {
                filter.contains("Hospital", ignoreCase = true) -> "Hospital"
                filter.contains("UPA", ignoreCase = true) -> "UPA"
                filter.contains("UBS", ignoreCase = true) -> "UBS"
                filter.contains("Farm", ignoreCase = true) -> "Farmácia"
                filter.contains("Lab", ignoreCase = true) -> "Laboratório"
                else -> "Clínica"
            }
            else -> "Clínica"
        }
    }

    private fun extractGoogleApiErrorMessage(body: String): String {
        return try {
            val err = JSONObject(body).optJSONObject("error")
            val msg = err?.optString("message").orEmpty()
            val status = err?.optString("status").orEmpty()
            if (status.isNotBlank() && msg.isNotBlank()) "$status: $msg" else msg.ifBlank { body.take(200) }
        } catch (_: Exception) {
            body.take(200)
        }
    }

    private fun prioritizeError(errors: List<PlacesSearchError>): PlacesSearchError? {
        if (errors.isEmpty()) return null
        return errors.firstOrNull { it is PlacesSearchError.ApiNotActivated }
            ?: errors.firstOrNull { it is PlacesSearchError.PermissionDenied403 }
            ?: errors.firstOrNull { it is PlacesSearchError.ApiKeyMissing }
            ?: errors.firstOrNull { it is PlacesSearchError.QuotaExceeded }
            ?: errors.firstOrNull { it is PlacesSearchError.ServerTimeout }
            ?: errors.firstOrNull { it is PlacesSearchError.ServerConnectionError }
            ?: errors.firstOrNull { it is PlacesSearchError.UnknownError }
            ?: errors.firstOrNull { it is PlacesSearchError.NoInternet }
            ?: errors.first()
    }

    private fun computeBoundingCoordinates(
        latitude: Double,
        longitude: Double,
        radiusMeters: Int
    ): List<Double> {
        val deltaDeg = radiusMeters / 111000.0
        val cosLat = cos(Math.toRadians(latitude)).coerceAtLeast(0.1)
        val swLat = (latitude - deltaDeg).coerceIn(-89.9, 89.9)
        val neLat = (latitude + deltaDeg).coerceIn(-89.9, 89.9)
        val swLng = (longitude - deltaDeg / cosLat).coerceIn(-179.9, 179.9)
        val neLng = (longitude + deltaDeg / cosLat).coerceIn(-179.9, 179.9)
        return listOf(swLat, swLng, neLat, neLng)
    }

    private data class BatchOutcome(
        val places: List<Establishment>,
        val error: PlacesSearchError?,
        val succeeded: Boolean
    )

    companion object {
        private const val TAG = "PlacesService"
        private const val USER_AGENT = "SaudePertoAndroid/1.0"

        private val OVERPASS_MIRRORS = listOf(
            "https://maps.mail.ru/osm/tools/overpass/api/interpreter",
            "https://overpass-api.de/api/interpreter"
        )

        private val BLOCKED_NON_HEALTH_OSM_VALUES = setOf(
            "fuel", "parking", "parking_space", "restaurant", "cafe", "bar", "pub",
            "fast_food", "school", "university", "college", "kindergarten", "bank", "atm",
            "bus_station", "bus_stop", "supermarket", "convenience", "marketplace", "hotel",
            "guest_house", "motel", "car_wash", "car_repair", "place_of_worship", "police",
            "post_office", "fire_station", "townhall", "courthouse", "library", "veterinary"
        )

        private val STRICT_HEALTH_NAME_TERMS = listOf(
            "hospital", "maternidade", "santa casa", "hemocentro",
            "upa", "pronto atendimento", "pronto-atendimento", "pronto socorro",
            "ubs", "posto de saude", "posto de saúde", "unidade basica", "unidade básica",
            "centro de saude", "centro de saúde", "esf ",
            "clinica", "clínica", "policlinica", "policlínica", "centro medico", "centro médico",
            "consultorio", "consultório", "odontolog", "fisioterap",
            "farmacia", "farmácia", "drogaria", "pague menos", "drogasil",
            "analises clinicas", "análises clínicas", "laboratório clínico", "laboratorio clinico",
            "laboratório médico", "laboratorio medico"
        )

        fun buildOverpassQuery(
            swLat: Double,
            swLng: Double,
            neLat: Double,
            neLng: Double,
            category: String
        ): String {
            val clauses = when (category) {
                "Hospitais" -> listOf(
                    """nw["amenity"="hospital"];""",
                    """nw["healthcare"="hospital"];"""
                )
                "UPAs" -> listOf(
                    """nw["amenity"="clinic"]["emergency"="yes"];""",
                    """nw["amenity"="hospital"]["emergency"="yes"];""",
                    """nw["healthcare"="clinic"]["emergency"="yes"];"""
                )
                "UBS", "UBS & Postos" -> listOf(
                    """nw["amenity"="clinic"];""",
                    """nw["healthcare"="centre"];""",
                    """nw["amenity"="doctors"];"""
                )
                "Clínicas" -> listOf(
                    """nw["amenity"="clinic"];""",
                    """nw["amenity"="doctors"];""",
                    """nw["amenity"="dentist"];"""
                )
                "Farmácias" -> listOf(
                    """nw["amenity"="pharmacy"];""",
                    """nw["shop"="chemist"];"""
                )
                "Laboratórios" -> listOf(
                    """nw["healthcare"="laboratory"];"""
                )
                else -> listOf(
                    """nw["amenity"="hospital"];""",
                    """nw["amenity"="pharmacy"];""",
                    """nw["amenity"="clinic"];""",
                    """nw["amenity"="doctors"];""",
                    """nw["healthcare"="laboratory"];""",
                    """nw["healthcare"="centre"];"""
                )
            }

            return String.format(
                Locale.US,
                "[out:json][timeout:9][bbox:%.5f,%.5f,%.5f,%.5f];(%s);out center tags 250;",
                swLat, swLng, neLat, neLng,
                clauses.joinToString("")
            )
        }

        fun buildPhotonQueriesForCategory(category: String): List<String> {
            return when (category) {
                "Hospitais" -> listOf("hospital", "maternidade")
                "UPAs" -> listOf("UPA", "pronto atendimento")
                "UBS", "UBS & Postos" -> listOf("UBS", "posto de saude", "unidade basica")
                "Clínicas" -> listOf("clinica", "policlinica")
                "Farmácias" -> listOf("farmacia", "drogaria")
                "Laboratórios" -> listOf("laboratorio", "analises clinicas")
                else -> listOf(
                    "hospital",
                    "UPA",
                    "UBS",
                    "posto de saude",
                    "farmacia",
                    "drogaria",
                    "clinica",
                    "laboratorio"
                )
            }
        }

        fun normalizeOsmId(osmType: String, osmId: Long): String {
            val normalizedType = when (osmType.trim().lowercase(Locale.ROOT)) {
                "n", "node" -> "node"
                "w", "way" -> "way"
                "r", "relation" -> "relation"
                else -> "node"
            }
            return "osm_${normalizedType}_$osmId"
        }

        fun parseOverpassResponse(
            responseBody: String,
            categoryFilter: String = "Todos"
        ): List<Establishment> {
            val results = mutableListOf<Establishment>()
            try {
                val root = JSONObject(responseBody)
                val elements = root.optJSONArray("elements") ?: return emptyList()
                for (i in 0 until elements.length()) {
                    val el = elements.optJSONObject(i) ?: continue
                    val typeStr = el.optString("type", "node")
                    val idNum = el.optLong("id", 0L)
                    if (idNum == 0L) continue

                    val centerObj = el.optJSONObject("center")
                    val lat = if (el.has("lat")) el.optDouble("lat", 0.0) else centerObj?.optDouble("lat", 0.0) ?: 0.0
                    val lon = if (el.has("lon")) el.optDouble("lon", 0.0) else centerObj?.optDouble("lon", 0.0) ?: 0.0
                    if (lat == 0.0 && lon == 0.0) continue

                    val tags = el.optJSONObject("tags") ?: continue
                    val rawName = tags.optString("name")
                        .ifBlank { tags.optString("official_name") }
                        .ifBlank { tags.optString("short_name") }
                        .ifBlank { tags.optString("operator") }
                        .trim()

                    val amenity = tags.optString("amenity").trim()
                    val healthcare = tags.optString("healthcare").trim()
                    val shop = tags.optString("shop").trim()
                    val emergency = tags.optString("emergency").trim()
                    val speciality = tags.optString("healthcare:speciality").trim()

                    val fallbackName = when {
                        amenity == "hospital" || healthcare == "hospital" -> "Hospital"
                        amenity == "pharmacy" || healthcare == "pharmacy" || shop == "chemist" -> "Farmácia"
                        healthcare == "laboratory" -> "Laboratório de Análises"
                        healthcare == "centre" -> "Unidade de Saúde"
                        amenity == "dentist" -> "Consultório Odontológico"
                        amenity == "clinic" || healthcare == "clinic" -> "Clínica Médica"
                        amenity == "doctors" || healthcare == "doctor" -> "Consultório Médico"
                        else -> ""
                    }
                    val displayName = rawName.ifBlank { fallbackName }
                    if (displayName.isBlank()) continue

                    val categoryLabel = determineCategoryFromOsm(
                        name = displayName,
                        amenity = amenity,
                        healthcare = healthcare,
                        shop = shop,
                        emergency = emergency,
                        speciality = speciality,
                        filter = categoryFilter
                    )

                    val address = formatOverpassAddress(tags)
                    val phone = tags.optString("phone")
                        .ifBlank { tags.optString("contact:phone") }
                        .ifBlank { tags.optString("contact:mobile") }
                        .trim()
                    val openHours = tags.optString("opening_hours")
                        .let { normalizeOpenHoursLabel(it) }

                    val specialties = buildSpecialtiesList(categoryLabel, speciality, emergency)

                    results.add(
                        Establishment(
                            id = normalizeOsmId(typeStr, idNum),
                            name = displayName,
                            type = categoryLabel,
                            address = address,
                            latitude = lat,
                            longitude = lon,
                            phone = phone,
                            rating = 4.6,
                            openHours = openHours,
                            specialties = specialties
                        )
                    )
                }
            } catch (e: Exception) {
                Log.w(TAG, "Error parsing Overpass JSON", e)
            }
            return results
        }

        fun isPhotonHealthFeature(
            name: String,
            osmKey: String,
            osmValue: String
        ): Boolean {
            val key = osmKey.trim().lowercase(Locale.ROOT)
            val value = osmValue.trim().lowercase(Locale.ROOT)
            val lowerName = name.trim().lowercase(Locale.ROOT)

            if (key == "healthcare") return true
            if (key == "amenity" && value in setOf("hospital", "clinic", "doctors", "pharmacy", "dentist")) {
                return true
            }
            if (key == "shop" && value == "chemist") return true

            if (value in BLOCKED_NON_HEALTH_OSM_VALUES) {
                return false
            }

            if (lowerName.isBlank()) return false
            return STRICT_HEALTH_NAME_TERMS.any { term -> lowerName.contains(term) }
        }

        fun parsePhotonResponse(
            responseBody: String,
            categoryFilter: String = "Todos"
        ): List<Establishment> {
            val results = mutableListOf<Establishment>()
            try {
                val root = JSONObject(responseBody)
                val features = root.optJSONArray("features") ?: return emptyList()
                for (i in 0 until features.length()) {
                    val f = features.optJSONObject(i) ?: continue
                    val coords = f.optJSONObject("geometry")?.optJSONArray("coordinates") ?: continue
                    val lon = coords.optDouble(0, Double.NaN)
                    val lat = coords.optDouble(1, Double.NaN)
                    if (lat.isNaN() || lon.isNaN()) continue

                    val props = f.optJSONObject("properties") ?: continue
                    val name = props.optString("name").trim()
                    val osmKey = props.optString("osm_key").trim()
                    val osmValue = props.optString("osm_value").trim()

                    if (!isPhotonHealthFeature(name, osmKey, osmValue)) continue
                    if (name.isBlank()) continue

                    val osmType = props.optString("osm_type", "N")
                    val osmId = props.optLong("osm_id", 0L)
                    val id = if (osmId != 0L) {
                        normalizeOsmId(osmType, osmId)
                    } else {
                        "photon_${lat}_${lon}"
                    }

                    val amenity = if (osmKey.equals("amenity", true)) osmValue else ""
                    val healthcare = if (osmKey.equals("healthcare", true)) osmValue else ""
                    val shop = if (osmKey.equals("shop", true)) osmValue else ""

                    val categoryLabel = determineCategoryFromOsm(
                        name = name,
                        amenity = amenity,
                        healthcare = healthcare,
                        shop = shop,
                        emergency = "",
                        speciality = "",
                        filter = categoryFilter
                    )

                    val address = formatPhotonAddress(props).ifBlank { "Endereço próximo" }

                    results.add(
                        Establishment(
                            id = id,
                            name = name,
                            type = categoryLabel,
                            address = address,
                            latitude = lat,
                            longitude = lon,
                            phone = "",
                            rating = 4.6,
                            openHours = "Horário sob consulta",
                            specialties = listOf("Atendimento Geral", categoryLabel)
                        )
                    )
                }
            } catch (e: Exception) {
                Log.w(TAG, "Error parsing Photon JSON", e)
            }
            return results
        }

        private fun determineCategoryFromOsm(
            name: String,
            amenity: String,
            healthcare: String,
            shop: String,
            emergency: String,
            speciality: String,
            filter: String
        ): String {
            val allText = "$name $amenity $healthcare $shop $speciality".lowercase(Locale.ROOT)
            return when {
                allText.contains("upa") ||
                    allText.contains("pronto atendimento") ||
                    allText.contains("pronto-atendimento") ||
                    allText.contains("pronto socorro") ||
                    (emergency.equals("yes", true) && amenity == "clinic") -> "UPA"

                amenity == "hospital" ||
                    healthcare == "hospital" ||
                    allText.contains("hospital") ||
                    allText.contains("maternidade") ||
                    allText.contains("santa casa") ||
                    allText.contains("hemocentro") -> "Hospital"

                allText.contains("ubs") ||
                    allText.contains("posto de saude") ||
                    allText.contains("posto de saúde") ||
                    allText.contains("unidade basica") ||
                    allText.contains("unidade básica") ||
                    allText.contains("centro de saude") ||
                    allText.contains("centro de saúde") ||
                    allText.contains("esf ") ||
                    healthcare == "centre" -> "UBS"

                amenity == "pharmacy" ||
                    healthcare == "pharmacy" ||
                    shop == "chemist" ||
                    allText.contains("farmacia") ||
                    allText.contains("farmácia") ||
                    allText.contains("drogaria") ||
                    allText.contains("pague menos") ||
                    allText.contains("drogasil") -> "Farmácia"

                healthcare == "laboratory" ||
                    allText.contains("laboratorio") ||
                    allText.contains("laboratório") ||
                    allText.contains("analises clinicas") ||
                    allText.contains("análises clínicas") -> "Laboratório"

                amenity in setOf("clinic", "doctors", "dentist") ||
                    healthcare in setOf("clinic", "doctor", "physiotherapist") ||
                    allText.contains("clinica") ||
                    allText.contains("clínica") ||
                    allText.contains("policlinica") ||
                    allText.contains("consultorio") -> "Clínica"

                filter != "Todos" && filter != "Favoritos" -> when {
                    filter.contains("Hospital", ignoreCase = true) -> "Hospital"
                    filter.contains("UPA", ignoreCase = true) -> "UPA"
                    filter.contains("UBS", ignoreCase = true) -> "UBS"
                    filter.contains("Farm", ignoreCase = true) -> "Farmácia"
                    filter.contains("Lab", ignoreCase = true) -> "Laboratório"
                    else -> "Clínica"
                }

                else -> "Clínica"
            }
        }

        private fun formatOverpassAddress(tags: JSONObject): String {
            val street = tags.optString("addr:street").trim()
            val number = tags.optString("addr:housenumber").trim()
            val suburb = tags.optString("addr:suburb")
                .ifBlank { tags.optString("addr:neighbourhood") }
                .trim()
            val city = tags.optString("addr:city").trim()
            val state = tags.optString("addr:state").trim()

            val streetPart = when {
                street.isNotBlank() && number.isNotBlank() -> "$street, $number"
                street.isNotBlank() -> street
                else -> ""
            }
            val cityState = when {
                city.isNotBlank() && state.isNotBlank() -> "$city - $state"
                city.isNotBlank() -> city
                else -> ""
            }
            val parts = listOf(streetPart, suburb, cityState).filter { it.isNotBlank() }
            return if (parts.isNotEmpty()) {
                parts.joinToString(" - ")
            } else {
                tags.optString("addr:full").trim().ifBlank { "Endereço próximo" }
            }
        }

        private fun formatPhotonAddress(props: JSONObject): String {
            val street = props.optString("street").trim()
            val number = props.optString("housenumber").trim()
            val district = props.optString("district")
                .ifBlank { props.optString("suburb") }
                .trim()
            val city = props.optString("city")
                .ifBlank { props.optString("county") }
                .trim()
            val state = props.optString("state").trim()

            val streetPart = when {
                street.isNotBlank() && number.isNotBlank() -> "$street, $number"
                street.isNotBlank() -> street
                else -> ""
            }
            val cityState = when {
                city.isNotBlank() && state.isNotBlank() -> "$city - $state"
                city.isNotBlank() -> city
                else -> ""
            }
            return listOf(streetPart, district, cityState)
                .filter { it.isNotBlank() }
                .joinToString(" - ")
        }

        private fun normalizeOpenHoursLabel(raw: String): String {
            val cleaned = raw.trim()
            return when {
                cleaned.equals("24/7", ignoreCase = true) -> "Aberto 24 horas"
                cleaned.isNotBlank() -> cleaned
                else -> "Horário sob consulta"
            }
        }

        private fun buildSpecialtiesList(
            categoryLabel: String,
            speciality: String,
            emergency: String
        ): List<String> {
            val specs = mutableListOf("Atendimento Geral", categoryLabel)
            if (emergency.equals("yes", ignoreCase = true)) {
                specs.add("Urgência e Emergência")
            }
            if (speciality.isNotBlank()) {
                speciality.split(";", ",")
                    .map { it.trim().replace("_", " ") }
                    .filter { it.isNotBlank() }
                    .take(3)
                    .forEach { s ->
                        specs.add(s.replaceFirstChar { it.uppercase() })
                    }
            }
            return specs.distinct()
        }
    }
}
