package com.example

import com.example.data.Appointment
import com.example.data.Establishment
import com.example.data.SaudeDomainUtils
import com.google.firebase.Timestamp
import org.junit.Assert.*
import org.junit.Test
import java.util.Calendar

class SaudePertoLogicTest {

    @Test
    fun `default radius is 5km and supported radii match requirements`() {
        assertEquals(5000, SaudeDomainUtils.DEFAULT_RADIUS_METERS)
        assertEquals(listOf(1, 3, 5, 10, 15, 20, 30), SaudeDomainUtils.SUPPORTED_RADII_KM)
    }

    @Test
    fun `radius filter strictly filters by distance and sorts closest first`() {
        val centerLat = -2.9055
        val centerLng = -41.7734

        // ~0.5 km away
        val nearPharmacy = Establishment(
            id = "p1", name = "Farmácia Central", type = "Farmácia",
            latitude = -2.9095, longitude = -41.7734
        )
        // ~4.0 km away
        val midHospital = Establishment(
            id = "h1", name = "Hospital Regional", type = "Hospital",
            latitude = -2.9415, longitude = -41.7734
        )
        // ~12.0 km away
        val farUbs = Establishment(
            id = "u1", name = "UBS Rural", type = "UBS",
            latitude = -3.0135, longitude = -41.7734
        )

        val all = listOf(farUbs, midHospital, nearPharmacy)

        val within5km = SaudeDomainUtils.filterAndSortByRadius(all, centerLat, centerLng, 5000, "Todos")
        assertEquals(listOf("p1", "h1"), within5km.map { it.id })

        val within1km = SaudeDomainUtils.filterAndSortByRadius(all, centerLat, centerLng, 1000, "Todos")
        assertEquals(listOf("p1"), within1km.map { it.id })

        val within15km = SaudeDomainUtils.filterAndSortByRadius(all, centerLat, centerLng, 15000, "Todos")
        assertEquals(listOf("p1", "h1", "u1"), within15km.map { it.id })

        val onlyHospitals = SaudeDomainUtils.filterAndSortByRadius(all, centerLat, centerLng, 15000, "Hospitais")
        assertEquals(listOf("h1"), onlyHospitals.map { it.id })
    }

    @Test
    fun `category filter matches all 7 health categories`() {
        assertTrue(SaudeDomainUtils.matchesCategoryFilter("Hospital", "Hospital Geral", "Hospitais"))
        assertTrue(SaudeDomainUtils.matchesCategoryFilter("UPA", "UPA 24h", "UPAs"))
        assertTrue(SaudeDomainUtils.matchesCategoryFilter("UBS", "Posto de Saúde", "UBS"))
        assertTrue(SaudeDomainUtils.matchesCategoryFilter("Clínica", "Clínica Vida", "Clínicas"))
        assertTrue(SaudeDomainUtils.matchesCategoryFilter("Farmácia", "Drogaria Pague Menos", "Farmácias"))
        assertTrue(SaudeDomainUtils.matchesCategoryFilter("Laboratório", "Lab Exames", "Laboratórios"))
        assertFalse(SaudeDomainUtils.matchesCategoryFilter("Farmácia", "Farmácia Popular", "Hospitais"))
    }

    @Test
    fun `appointment validation blocks past dates and missing fields`() {
        val fixedNow = Calendar.getInstance().apply {
            set(2026, Calendar.DECEMBER, 15, 10, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

        // Missing establishment
        assertFalse(
            SaudeDomainUtils.validateAppointmentInput(false, "Consulta Médica", "15/12/2026", "14:00", fixedNow).isValid
        )
        // Blank service type
        assertFalse(
            SaudeDomainUtils.validateAppointmentInput(true, "   ", "15/12/2026", "14:00", fixedNow).isValid
        )
        // Past date
        val pastResult = SaudeDomainUtils.validateAppointmentInput(true, "Consulta Médica", "14/12/2026", "14:00", fixedNow)
        assertFalse(pastResult.isValid)
        assertTrue(pastResult.errorMessage!!.contains("passada"))

        // Invalid time
        assertFalse(
            SaudeDomainUtils.validateAppointmentInput(true, "Consulta Médica", "15/12/2026", "25:99", fixedNow).isValid
        )

        // Valid today date and time
        assertTrue(
            SaudeDomainUtils.validateAppointmentInput(true, "Consulta Médica", "15/12/2026", "14:30", fixedNow).isValid
        )

        // Valid future date
        assertTrue(
            SaudeDomainUtils.validateAppointmentInput(true, "Vacinação", "20/12/2026", "09:00", fixedNow).isValid
        )
    }

    @Test
    fun `history normalization and chronological newest-first sorting`() {
        assertEquals("Agendado", SaudeDomainUtils.normalizeAppointmentStatus("pendente"))
        assertEquals("Agendado", SaudeDomainUtils.normalizeAppointmentStatus("confirmado"))
        assertEquals("Agendado", SaudeDomainUtils.normalizeAppointmentStatus("Agendado"))
        assertEquals("Concluído", SaudeDomainUtils.normalizeAppointmentStatus("concluido"))
        assertEquals("Cancelado", SaudeDomainUtils.normalizeAppointmentStatus("cancelado"))

        val older = Appointment(id = "a1", establishmentName = "UBS A", createdAt = Timestamp(1000, 0))
        val newest = Appointment(id = "a2", establishmentName = "Hospital B", createdAt = Timestamp(3000, 0))
        val middle = Appointment(id = "a3", establishmentName = "Clínica C", createdAt = Timestamp(2000, 0))

        val sorted = SaudeDomainUtils.sortAppointmentsNewestFirst(listOf(older, newest, middle))
        assertEquals(listOf("a2", "a3", "a1"), sorted.map { it.id })
    }

    @Test
    fun `deduplicateEstablishmentsByPlaceId collapses duplicates and keeps distinct places`() {
        val heda1 = Establishment(
            id = "place_ChIJ123", name = "Hospital Estadual Dirceu Arcoverde",
            type = "Hospital", latitude = -2.9055, longitude = -41.7734
        )
        val hedaDup = Establishment(
            id = "place_ChIJ123", name = "Hospital Estadual Dirceu Arcoverde",
            type = "Hospital", latitude = -2.9055, longitude = -41.7734
        )
        val ubsNearby = Establishment(
            id = "place_ChIJ456", name = "UBS São Vicente",
            type = "UBS", latitude = -2.9056, longitude = -41.7735
        )
        val deduped = SaudeDomainUtils.deduplicateEstablishmentsByPlaceId(listOf(heda1, hedaDup, ubsNearby))
        assertEquals(listOf("place_ChIJ123", "place_ChIJ456"), deduped.map { it.id })
    }

    @Test
    fun `generateSearchCenters expands to 5 sub-centers for large radii`() {
        val centers3km = SaudeDomainUtils.generateSearchCenters(-2.9055, -41.7734, 3000)
        assertEquals(1, centers3km.size)
        assertEquals(3000, centers3km.first().second)

        val centers10km = SaudeDomainUtils.generateSearchCenters(-2.9055, -41.7734, 10000)
        assertEquals(5, centers10km.size)
        assertTrue(centers10km.all { it.second in 6000..6500 })

        val centers30km = SaudeDomainUtils.generateSearchCenters(-2.9055, -41.7734, 30000)
        assertEquals(5, centers30km.size)
        assertTrue(centers30km.all { it.second in 18000..20000 })
    }

    @Test
    fun `classifyPlacesFailure differentiates 403, not activated, quota, timeout, server error, and offline`() {
        assertTrue(
            SaudeDomainUtils.classifyPlacesFailure(httpCode = 403, rawMessage = "PERMISSION_DENIED")
                is com.example.data.PlacesSearchError.PermissionDenied403
        )
        assertTrue(
            SaudeDomainUtils.classifyPlacesFailure(httpCode = 401, rawMessage = "UNAUTHENTICATED")
                is com.example.data.PlacesSearchError.PermissionDenied403
        )
        assertTrue(
            SaudeDomainUtils.classifyPlacesFailure(httpCode = 403, rawMessage = "Places API (New) has not been used in project or it is disabled")
                is com.example.data.PlacesSearchError.ApiNotActivated
        )
        assertTrue(
            SaudeDomainUtils.classifyPlacesFailure(httpCode = 429, rawMessage = "RESOURCE_EXHAUSTED")
                is com.example.data.PlacesSearchError.QuotaExceeded
        )
        assertTrue(
            SaudeDomainUtils.classifyPlacesFailure(httpCode = 504, rawMessage = "Gateway Time-out", isDeviceOnline = true)
                is com.example.data.PlacesSearchError.ServerTimeout
        )
        assertTrue(
            SaudeDomainUtils.classifyPlacesFailure(rawMessage = "Socket timeout after 11s", isDeviceOnline = true)
                is com.example.data.PlacesSearchError.ServerTimeout
        )
        assertTrue(
            SaudeDomainUtils.classifyPlacesFailure(rawMessage = "Unable to resolve host places.googleapis.com", isDeviceOnline = true)
                is com.example.data.PlacesSearchError.ServerConnectionError
        )
        assertTrue(
            SaudeDomainUtils.classifyPlacesFailure(rawMessage = "Unable to resolve host places.googleapis.com", isDeviceOnline = false)
                is com.example.data.PlacesSearchError.NoInternet
        )
    }

    @Test
    fun `photon health filter rejects gas stations and accepts real health POIs`() {
        assertFalse(
            com.example.data.PlacesService.isPhotonHealthFeature(
                name = "Posto Pinheirão",
                osmKey = "amenity",
                osmValue = "fuel"
            )
        )
        assertFalse(
            com.example.data.PlacesService.isPhotonHealthFeature(
                name = "Auto Posto Parnaíba",
                osmKey = "amenity",
                osmValue = "fuel"
            )
        )
        assertTrue(
            com.example.data.PlacesService.isPhotonHealthFeature(
                name = "Posto de Saúde do Beira Mar",
                osmKey = "amenity",
                osmValue = "public_building"
            )
        )
        assertTrue(
            com.example.data.PlacesService.isPhotonHealthFeature(
                name = "Hospital Estadual Dirceu Arcoverde",
                osmKey = "amenity",
                osmValue = "hospital"
            )
        )
        assertTrue(
            com.example.data.PlacesService.isPhotonHealthFeature(
                name = "Drogasil",
                osmKey = "amenity",
                osmValue = "pharmacy"
            )
        )
        assertTrue(
            com.example.data.PlacesService.isPhotonHealthFeature(
                name = "Laboratório Raul Bacelar",
                osmKey = "healthcare",
                osmValue = "laboratory"
            )
        )
    }

    @Test
    fun `osm id normalization aligns Overpass and Photon identifiers`() {
        assertEquals("osm_way_251271549", com.example.data.PlacesService.normalizeOsmId("way", 251271549))
        assertEquals("osm_way_251271549", com.example.data.PlacesService.normalizeOsmId("W", 251271549))
        assertEquals("osm_node_998877", com.example.data.PlacesService.normalizeOsmId("N", 998877))
        assertEquals("osm_node_998877", com.example.data.PlacesService.normalizeOsmId("node", 998877))

        val fromOverpass = Establishment(
            id = com.example.data.PlacesService.normalizeOsmId("way", 251271549),
            name = "Hospital Estadual Dirceu Arcoverde",
            type = "Hospital",
            address = "Rua Ricardo Rodrigues Coimbra, 1650",
            latitude = -2.9281,
            longitude = -41.7483
        )
        val fromPhoton = Establishment(
            id = com.example.data.PlacesService.normalizeOsmId("W", 251271549),
            name = "Hospital Estadual Dirceu Arcoverde",
            type = "Hospital",
            address = "Endereço próximo",
            latitude = -2.9281,
            longitude = -41.7483
        )
        val deduped = SaudeDomainUtils.deduplicateEstablishmentsByPlaceId(listOf(fromOverpass, fromPhoton))
        assertEquals(1, deduped.size)
        assertEquals("Rua Ricardo Rodrigues Coimbra, 1650", deduped.first().address)
    }

    @Test
    fun `overpass query uses indexed nw bbox tags for fast execution`() {
        val qlHosp = com.example.data.PlacesService.buildOverpassQuery(-2.95, -41.82, -2.86, -41.72, "Hospitais")
        assertTrue(qlHosp.contains("[bbox:-2.95000,-41.82000,-2.86000,-41.72000]"))
        assertTrue(qlHosp.contains("""nw["amenity"="hospital"]"""))
        assertFalse(qlHosp.contains("nwr[\"name\"~"))

        val qlAll = com.example.data.PlacesService.buildOverpassQuery(-2.95, -41.82, -2.86, -41.72, "Todos")
        assertTrue(qlAll.contains("""nw["amenity"="pharmacy"]"""))
        assertTrue(qlAll.contains("""nw["healthcare"="laboratory"]"""))
        assertTrue(qlAll.contains("""nw["healthcare"="centre"]"""))
    }
}
