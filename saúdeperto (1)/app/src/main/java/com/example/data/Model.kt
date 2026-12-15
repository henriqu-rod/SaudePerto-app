package com.example.data

import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties

@IgnoreExtraProperties
data class User(
    @DocumentId val userId: String = "",
    val name: String = "",
    val email: String = "",
    val role: String = "patient", // "patient" or "establishment"
    val phone: String = "",
    val address: String = "",
    val favorites: List<String> = emptyList(), // establishment IDs
    val darkMode: Boolean = false,
    val notificationsEnabled: Boolean = true,
    val textSizeLarge: Boolean = false,
    val locationMode: String = "device", // "device" or "manual"
    val manualAddress: String = "",
    val manualLatitude: Double = 0.0,
    val manualLongitude: Double = 0.0,
    val locationUpdatedAt: Timestamp? = null,
    val createdAt: Timestamp? = null
)

@IgnoreExtraProperties
data class Establishment(
    @DocumentId val id: String = "",
    val name: String = "",
    val type: String = "UBS", // "Hospital", "UBS", "Clínica", "Farmácia", "Laboratório"
    val address: String = "",
    val latitude: Double = 0.0,
    val longitude: Double = 0.0,
    val phone: String = "",
    val rating: Double = 4.8,
    val openHours: String = "Seg a Sex: 08:00 - 18:00",
    val specialties: List<String> = emptyList()
)

@IgnoreExtraProperties
data class Appointment(
    @DocumentId val id: String = "",
    val patientUid: String = "",
    val patientName: String = "",
    val establishmentId: String = "",
    val establishmentName: String = "",
    val establishmentAddress: String = "",
    val specialty: String = "",
    val date: String = "",
    val time: String = "",
    val notes: String = "",
    val code: String = "",
    val status: String = "Agendado", // "Agendado", "Concluído", "Cancelado"
    val createdAt: Timestamp? = null
)

@IgnoreExtraProperties
data class Medicament(
    @DocumentId val id: String = "",
    val establishmentId: String = "",
    val establishmentName: String = "",
    val name: String = "",
    val dosage: String = "",
    val manufacturer: String = "MedPharma",
    val price: Double = 0.0,
    val inStock: Boolean = true,
    val category: String = "Geral",
    val requiresPrescription: Boolean = false,
    val isGeneric: Boolean = true
)

data class CartItem(
    val medicament: Medicament,
    val quantity: Int = 1
)

@IgnoreExtraProperties
data class Order(
    @DocumentId val id: String = "",
    val patientUid: String = "",
    val patientName: String = "",
    val establishmentId: String = "",
    val itemsSummary: String = "",
    val totalPrice: Double = 0.0,
    val fulfillmentType: String = "retirada", // "retirada" ou "entrega"
    val deliveryAddress: String = "",
    val trackingCode: String = "",
    val status: String = "solicitado", // "solicitado", "separando", "pronto", "entregue", "cancelado"
    val createdAt: Timestamp? = null
)
