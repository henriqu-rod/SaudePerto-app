package com.example.data

import java.util.Calendar
import java.util.Locale
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

sealed class PlacesSearchError(
    val title: String,
    val message: String
) {
    object NoInternet : PlacesSearchError(
        title = "Sem conexão com a internet",
        message = "Não foi possível conectar ao servidor de mapas. Verifique seu Wi-Fi ou dados móveis e toque em Tentar novamente."
    )

    object ApiKeyMissing : PlacesSearchError(
        title = "Configuração de busca ausente",
        message = "Não foi possível inicializar o serviço de busca de estabelecimentos."
    )

    data class ApiNotActivated(val details: String = "") : PlacesSearchError(
        title = "Serviço de busca não ativado",
        message = "O provedor de busca configurado não está ativado para este projeto." +
            if (details.isNotBlank()) " ($details)" else ""
    )

    data class PermissionDenied403(val details: String = "") : PlacesSearchError(
        title = "Erro 403 de autorização",
        message = "O serviço retornou acesso negado (403)." +
            if (details.isNotBlank()) " ($details)" else ""
    )

    object QuotaExceeded : PlacesSearchError(
        title = "Limite de solicitações atingido",
        message = "O servidor atingiu o limite temporário de consultas (429). Aguarde alguns segundos e toque em Tentar novamente."
    )

    data class ServerTimeout(val details: String = "") : PlacesSearchError(
        title = "Tempo limite esgotado",
        message = "O servidor de busca demorou para responder (timeout). Sua conexão pode estar ativa, mas o serviço externo está lento. Toque em Tentar novamente." +
            if (details.isNotBlank()) "\nDetalhes: $details" else ""
    )

    data class ServerConnectionError(val details: String = "") : PlacesSearchError(
        title = "Falha ao comunicar com o servidor",
        message = details.ifBlank { "Não foi possível completar a requisição com o servidor de estabelecimentos. Toque em Tentar novamente." }
    )

    data class UnknownError(val details: String = "") : PlacesSearchError(
        title = "Não foi possível carregar os estabelecimentos",
        message = details.ifBlank { "Ocorreu um erro inesperado ao consultar os estabelecimentos. Toque em Tentar novamente." }
    )
}

data class PlacesSearchOutcome(
    val establishments: List<Establishment>,
    val error: PlacesSearchError? = null
)

object SaudeDomainUtils {
    val SUPPORTED_RADII_KM = listOf(1, 3, 5, 10, 15, 20, 30)
    const val DEFAULT_RADIUS_METERS = 5000 // 5 km inicial

    val SERVICE_TYPES = listOf(
        "Consulta Médica",
        "Atendimento Geral / Clínica",
        "Vacinação",
        "Exame Laboratorial",
        "Retirada de Medicamentos",
        "Pronto Atendimento",
        "Odontologia",
        "Pediatria",
        "Ginecologia",
        "Cardiologia"
    )

    val TIME_SLOTS = listOf(
        "08:00", "09:00", "10:00", "11:00",
        "13:30", "14:30", "15:30", "16:30", "17:30"
    )

    fun haversineDistanceMeters(
        lat1: Double,
        lon1: Double,
        lat2: Double,
        lon2: Double
    ): Double {
        val earthRadiusMeters = 6371000.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2).pow(2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) *
            sin(dLon / 2).pow(2)
        val c = 2 * atan2(sqrt(a), sqrt(1 - a))
        return earthRadiusMeters * c
    }

    /**
     * Offset a geographic coordinate by northMeters and eastMeters to create
     * complementary search sub-centers for large search radii (e.g. 10-30 km).
     */
    fun offsetCoordinates(
        lat: Double,
        lng: Double,
        northMeters: Double,
        eastMeters: Double
    ): Pair<Double, Double> {
        val earthRadius = 6378137.0
        val dLat = northMeters / earthRadius
        val dLng = eastMeters / (earthRadius * cos(Math.toRadians(lat)).coerceAtLeast(0.1))
        return Pair(
            lat + Math.toDegrees(dLat),
            lng + Math.toDegrees(dLng)
        )
    }

    fun generateSearchCenters(
        centerLat: Double,
        centerLng: Double,
        radiusMeters: Int
    ): List<Pair<Pair<Double, Double>, Int>> {
        if (radiusMeters < 10000) {
            return listOf(Pair(centerLat to centerLng, radiusMeters))
        }
        val offset = radiusMeters * 0.45
        val subRadius = (radiusMeters * 0.62).toInt().coerceAtMost(50000)
        return listOf(
            Pair(centerLat to centerLng, subRadius),
            Pair(offsetCoordinates(centerLat, centerLng, offset, 0.0), subRadius),
            Pair(offsetCoordinates(centerLat, centerLng, -offset, 0.0), subRadius),
            Pair(offsetCoordinates(centerLat, centerLng, 0.0, offset), subRadius),
            Pair(offsetCoordinates(centerLat, centerLng, 0.0, -offset), subRadius)
        )
    }

    fun deduplicateEstablishmentsByPlaceId(establishments: List<Establishment>): List<Establishment> {
        val seenIds = HashSet<String>()
        val result = mutableListOf<Establishment>()

        for (est in establishments) {
            if (est.latitude == 0.0 && est.longitude == 0.0) continue
            val normalizedId = est.id.removePrefix("place_").trim()
            val hasUniqueSourceId = normalizedId.isNotBlank() && !normalizedId.startsWith("geo_")

            if (hasUniqueSourceId && !seenIds.add(normalizedId)) {
                continue
            }

            // Also collapse same-name entries within 60m (e.g. node + way polygon for same unit)
            val duplicateIdx = result.indexOfFirst { existing ->
                existing.name.equals(est.name, ignoreCase = true) &&
                    haversineDistanceMeters(existing.latitude, existing.longitude, est.latitude, est.longitude) < 60.0
            }
            if (duplicateIdx >= 0) {
                // Keep whichever entry has richer address/phone info
                val existing = result[duplicateIdx]
                val estScore = (if (est.address != "Endereço próximo" && est.address.isNotBlank()) 2 else 0) +
                    (if (est.phone.isNotBlank()) 1 else 0)
                val existingScore = (if (existing.address != "Endereço próximo" && existing.address.isNotBlank()) 2 else 0) +
                    (if (existing.phone.isNotBlank()) 1 else 0)
                if (estScore > existingScore) {
                    result[duplicateIdx] = est
                }
            } else {
                result.add(est)
            }
        }
        return result
    }

    fun filterAndSortByRadius(
        establishments: List<Establishment>,
        centerLat: Double,
        centerLng: Double,
        radiusMeters: Int,
        categoryFilter: String = "Todos"
    ): List<Establishment> {
        return deduplicateEstablishmentsByPlaceId(establishments)
            .filter { est ->
                haversineDistanceMeters(centerLat, centerLng, est.latitude, est.longitude) <= radiusMeters
            }
            .filter { est -> matchesCategoryFilter(est.type, est.name, categoryFilter) }
            .sortedBy { est ->
                haversineDistanceMeters(centerLat, centerLng, est.latitude, est.longitude)
            }
    }

    fun matchesCategoryFilter(type: String, name: String, categoryFilter: String): Boolean {
        return when (categoryFilter) {
            "Todos", "Favoritos" -> true
            "Hospitais" -> type.contains("Hospital", ignoreCase = true) ||
                name.contains("Hospital", ignoreCase = true) ||
                name.contains("Maternidade", ignoreCase = true) ||
                name.contains("Santa Casa", ignoreCase = true) ||
                name.contains("Hemocentro", ignoreCase = true)
            "UPAs" -> type.contains("UPA", ignoreCase = true) ||
                name.contains("UPA", ignoreCase = true) ||
                name.contains("Pronto Atendimento", ignoreCase = true) ||
                name.contains("Pronto-Atendimento", ignoreCase = true) ||
                name.contains("Pronto Socorro", ignoreCase = true)
            "UBS", "UBS & Postos" -> type.contains("UBS", ignoreCase = true) ||
                type.contains("Posto", ignoreCase = true) ||
                name.contains("UBS", ignoreCase = true) ||
                name.contains("Posto de Saúde", ignoreCase = true) ||
                name.contains("Posto de Saude", ignoreCase = true) ||
                name.contains("Unidade Básica", ignoreCase = true) ||
                name.contains("Unidade Basica", ignoreCase = true) ||
                name.contains("Centro de Saúde", ignoreCase = true) ||
                name.contains("Centro de Saude", ignoreCase = true) ||
                name.contains("ESF", ignoreCase = true)
            "Clínicas" -> type.contains("Clínica", ignoreCase = true) ||
                type.contains("Clinica", ignoreCase = true) ||
                name.contains("Clínica", ignoreCase = true) ||
                name.contains("Clinica", ignoreCase = true) ||
                name.contains("Centro Médico", ignoreCase = true) ||
                name.contains("Centro Medico", ignoreCase = true) ||
                name.contains("Policlínica", ignoreCase = true) ||
                name.contains("Consultório", ignoreCase = true) ||
                name.contains("Fisioterapia", ignoreCase = true) ||
                name.contains("Odonto", ignoreCase = true)
            "Farmácias" -> type.contains("Farmácia", ignoreCase = true) ||
                type.contains("Farmacia", ignoreCase = true) ||
                type.contains("Drogaria", ignoreCase = true) ||
                name.contains("Farmácia", ignoreCase = true) ||
                name.contains("Farmacia", ignoreCase = true) ||
                name.contains("Drogaria", ignoreCase = true) ||
                name.contains("Pague Menos", ignoreCase = true) ||
                name.contains("Drogasil", ignoreCase = true)
            "Laboratórios" -> type.contains("Laboratório", ignoreCase = true) ||
                type.contains("Laboratorio", ignoreCase = true) ||
                name.contains("Laboratório", ignoreCase = true) ||
                name.contains("Laboratorio", ignoreCase = true) ||
                name.contains("Análises Clínicas", ignoreCase = true) ||
                name.contains("Analises Clinicas", ignoreCase = true)
            else -> type.equals(categoryFilter, ignoreCase = true)
        }
    }

    fun classifyPlacesFailure(
        httpCode: Int? = null,
        statusCode: Int? = null,
        rawMessage: String? = null,
        isDeviceOnline: Boolean = true
    ): PlacesSearchError {
        val msg = (rawMessage ?: "").lowercase(Locale.ROOT)
        return when {
            !isDeviceOnline -> PlacesSearchError.NoInternet

            httpCode == 429 ||
                statusCode == 9005 || // PlacesStatusCodes.OVER_QUERY_LIMIT
                msg.contains("resource_exhausted") ||
                msg.contains("over_query_limit") ||
                msg.contains("quota") ||
                msg.contains("rate limit") -> PlacesSearchError.QuotaExceeded

            msg.contains("not activated") ||
                msg.contains("has not been used") ||
                msg.contains("is disabled") ||
                msg.contains("service_disabled") ||
                msg.contains("api_not_activated") -> PlacesSearchError.ApiNotActivated(rawMessage ?: "")

            httpCode == 401 ||
                httpCode == 403 ||
                statusCode == 9011 || // PlacesStatusCodes.REQUEST_DENIED
                msg.contains("permission_denied") ||
                msg.contains("access_denied") ||
                msg.contains("request_denied") ||
                msg.contains("permission denied") ||
                msg.contains("forbidden") ||
                msg.contains("unauthenticated") ||
                msg.contains("api key not valid") -> PlacesSearchError.PermissionDenied403(rawMessage ?: "")

            httpCode == 504 ||
                msg.contains("timeout") ||
                msg.contains("timed out") ||
                msg.contains("gateway time-out") -> PlacesSearchError.ServerTimeout(rawMessage ?: "")

            msg.contains("unable to resolve host") ||
                msg.contains("unknownhost") ||
                msg.contains("network is unreachable") ||
                msg.contains("no address associated") -> {
                if (!isDeviceOnline) PlacesSearchError.NoInternet
                else PlacesSearchError.ServerConnectionError(rawMessage ?: "Falha de resolução DNS ao conectar ao servidor.")
            }

            msg.contains("failed to connect") ||
                msg.contains("connection refused") ||
                msg.contains("ssl") ||
                msg.contains("certificate") -> PlacesSearchError.ServerConnectionError(rawMessage ?: "")

            else -> PlacesSearchError.UnknownError(rawMessage ?: "")
        }
    }

    data class ValidationResult(
        val isValid: Boolean,
        val errorMessage: String? = null
    )

    fun parseDateToStartOfDayMillis(dateStr: String): Long? {
        val parts = dateStr.trim().split("/")
        if (parts.size != 3) return null
        val day = parts[0].toIntOrNull() ?: return null
        val month = parts[1].toIntOrNull() ?: return null
        val year = parts[2].toIntOrNull() ?: return null
        if (year < 2000 || month !in 1..12 || day !in 1..31) return null

        val cal = Calendar.getInstance().apply {
            isLenient = false
            set(Calendar.YEAR, year)
            set(Calendar.MONTH, month - 1)
            set(Calendar.DAY_OF_MONTH, day)
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        return try {
            cal.timeInMillis
        } catch (e: Exception) {
            null
        }
    }

    fun startOfTodayMillis(nowMillis: Long = System.currentTimeMillis()): Long {
        val cal = Calendar.getInstance().apply {
            timeInMillis = nowMillis
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        return cal.timeInMillis
    }

    fun formatDateMillis(millis: Long): String {
        val cal = Calendar.getInstance().apply { timeInMillis = millis }
        return String.format(
            Locale("pt", "BR"),
            "%02d/%02d/%04d",
            cal.get(Calendar.DAY_OF_MONTH),
            cal.get(Calendar.MONTH) + 1,
            cal.get(Calendar.YEAR)
        )
    }

    fun isValidTimeFormat(timeStr: String): Boolean {
        val trimmed = timeStr.trim()
        val match = Regex("^([01]?\\d|2[0-3]):([0-5]\\d)$").matchEntire(trimmed)
        return match != null
    }

    fun validateAppointmentInput(
        hasEstablishment: Boolean,
        serviceType: String,
        dateStr: String,
        timeStr: String,
        nowMillis: Long = System.currentTimeMillis()
    ): ValidationResult {
        if (!hasEstablishment) {
            return ValidationResult(false, "Selecione um estabelecimento de saúde.")
        }
        if (serviceType.isBlank()) {
            return ValidationResult(false, "Selecione ou informe o tipo de atendimento.")
        }
        val dateMillis = parseDateToStartOfDayMillis(dateStr)
            ?: return ValidationResult(false, "Informe uma data válida no formato DD/MM/AAAA.")
        val todayMillis = startOfTodayMillis(nowMillis)
        if (dateMillis < todayMillis) {
            return ValidationResult(false, "Não é possível agendar em uma data passada.")
        }
        if (!isValidTimeFormat(timeStr)) {
            return ValidationResult(false, "Informe um horário válido no formato HH:MM.")
        }
        return ValidationResult(true)
    }

    fun normalizeAppointmentStatus(status: String): String {
        return when (status.trim().lowercase(Locale.ROOT)) {
            "concluido", "concluído" -> "Concluído"
            "cancelado" -> "Cancelado"
            "agendado", "pendente", "confirmado", "" -> "Agendado"
            else -> status.replaceFirstChar { it.uppercase() }
        }
    }

    fun sortAppointmentsNewestFirst(appointments: List<Appointment>): List<Appointment> {
        return appointments.sortedWith(
            compareByDescending<Appointment> { it.createdAt?.seconds ?: Long.MIN_VALUE }
                .thenByDescending { parseDateToStartOfDayMillis(it.date) ?: 0L }
                .thenByDescending { it.time }
        )
    }
}
