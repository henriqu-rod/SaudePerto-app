package com.example.data

import android.content.Context
import android.util.Log
import com.example.R
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await
import java.util.UUID

class SaudeRepository(context: Context) {
    private val dbId = context.getString(R.string.firestore_database_id)
    private val db = FirebaseFirestore.getInstance(dbId)

    suspend fun seedInitialDataIfNeeded() {
        try {
            // Permanently purge any old demo establishments from remote Firestore
            val snapshotEst = db.collection("establishments").get().await()
            for (doc in snapshotEst.documents) {
                val address = doc.getString("address") ?: ""
                val lat = doc.getDouble("latitude") ?: 0.0
                if ((lat < -22.0 && lat > -25.0) || address.contains("São Paulo", ignoreCase = true) || address.contains("SP", ignoreCase = true) || doc.id.startsWith("est_")) {
                    db.collection("establishments").document(doc.id).delete()
                }
            }

            // Only real establishments from Google Places / registered users are loaded
            val snapshotMed = db.collection("medicaments").limit(1).get().await()
            if (snapshotMed.isEmpty) {

                val sampleMedicaments = listOf(
                    Medicament(
                        id = "med_1",
                        establishmentId = "est_4",
                        establishmentName = "Farmácia Popular Bem-Estar",
                        name = "Paracetamol",
                        dosage = "500mg 20 comprimidos",
                        manufacturer = "Medley",
                        price = 12.50,
                        inStock = true,
                        category = "Analgésico",
                        requiresPrescription = false,
                        isGeneric = true
                    ),
                    Medicament(
                        id = "med_2",
                        establishmentId = "est_4",
                        establishmentName = "Farmácia Popular Bem-Estar",
                        name = "Dipirona Sódica",
                        dosage = "500mg/mL 20ml",
                        manufacturer = "Neo Química",
                        price = 8.90,
                        inStock = true,
                        category = "Analgésico",
                        requiresPrescription = false,
                        isGeneric = true
                    ),
                    Medicament(
                        id = "med_3",
                        establishmentId = "est_4",
                        establishmentName = "Farmácia Popular Bem-Estar",
                        name = "Ibuprofeno",
                        dosage = "600mg 10 cápsulas",
                        manufacturer = "EMS",
                        price = 19.90,
                        inStock = true,
                        category = "Anti-inflamatório",
                        requiresPrescription = false,
                        isGeneric = true
                    ),
                    Medicament(
                        id = "med_4",
                        establishmentId = "est_4",
                        establishmentName = "Farmácia Popular Bem-Estar",
                        name = "Omeprazol",
                        dosage = "20mg 28 cápsulas",
                        manufacturer = "Eurofarma",
                        price = 24.00,
                        inStock = true,
                        category = "Gastro",
                        requiresPrescription = true,
                        isGeneric = true
                    ),
                    Medicament(
                        id = "med_5",
                        establishmentId = "est_4",
                        establishmentName = "Farmácia Popular Bem-Estar",
                        name = "Losartana Potássica",
                        dosage = "50mg 30 comprimidos",
                        manufacturer = "Sandoz",
                        price = 15.00,
                        inStock = true,
                        category = "Cardiovascular",
                        requiresPrescription = true,
                        isGeneric = true
                    )
                )

                for (med in sampleMedicaments) {
                    db.collection("medicaments").document(med.id).set(med).await()
                }
            }
        } catch (e: Exception) {
            Log.e("SaudeRepository", "Error seeding initial data", e)
        }
    }

    fun observeEstablishments(): Flow<List<Establishment>> = callbackFlow {
        val listener = db.collection("establishments")
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    close(error)
                    return@addSnapshotListener
                }
                val list = snapshot?.documents?.mapNotNull { it.toObject(Establishment::class.java) } ?: emptyList()
                trySend(list)
            }
        awaitClose { listener.remove() }
    }

    fun observeMedicaments(): Flow<List<Medicament>> = callbackFlow {
        val listener = db.collection("medicaments")
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    close(error)
                    return@addSnapshotListener
                }
                val list = snapshot?.documents?.mapNotNull { it.toObject(Medicament::class.java) } ?: emptyList()
                trySend(list)
            }
        awaitClose { listener.remove() }
    }

    fun observeAppointmentsForUser(uid: String): Flow<List<Appointment>> = callbackFlow {
        if (uid.isBlank()) {
            trySend(emptyList())
            awaitClose {}
            return@callbackFlow
        }
        val listener = db.collection("appointments")
            .whereEqualTo("patientUid", uid)
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    close(error)
                    return@addSnapshotListener
                }
                val list = snapshot?.documents?.mapNotNull { it.toObject(Appointment::class.java) } ?: emptyList()
                trySend(list)
            }
        awaitClose { listener.remove() }
    }

    fun observeAppointmentsForEstablishment(estId: String): Flow<List<Appointment>> = callbackFlow {
        if (estId.isBlank()) {
            trySend(emptyList())
            awaitClose {}
            return@callbackFlow
        }
        val listener = db.collection("appointments")
            .whereEqualTo("establishmentId", estId)
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    close(error)
                    return@addSnapshotListener
                }
                val list = snapshot?.documents?.mapNotNull { it.toObject(Appointment::class.java) } ?: emptyList()
                trySend(list)
            }
        awaitClose { listener.remove() }
    }

    fun observeOrdersForUser(uid: String): Flow<List<Order>> = callbackFlow {
        if (uid.isBlank()) {
            trySend(emptyList())
            awaitClose {}
            return@callbackFlow
        }
        val listener = db.collection("orders")
            .whereEqualTo("patientUid", uid)
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    close(error)
                    return@addSnapshotListener
                }
                val list = snapshot?.documents?.mapNotNull { it.toObject(Order::class.java) } ?: emptyList()
                trySend(list)
            }
        awaitClose { listener.remove() }
    }

    suspend fun saveUser(user: User): Result<Unit> = try {
        db.collection("users").document(user.userId).set(user).await()
        Result.success(Unit)
    } catch (e: Exception) {
        Result.failure(e)
    }

    suspend fun getUser(userId: String): User? = try {
        val doc = db.collection("users").document(userId).get().await()
        doc.toObject(User::class.java)
    } catch (e: Exception) {
        null
    }

    suspend fun updateUserProfile(userId: String, name: String, phone: String, address: String): Result<Unit> = try {
        db.collection("users").document(userId).update(
            mapOf(
                "name" to name,
                "phone" to phone,
                "address" to address
            )
        ).await()
        Result.success(Unit)
    } catch (e: Exception) {
        Result.failure(e)
    }

    suspend fun updateUserLocationPreferences(
        userId: String,
        locationMode: String,
        manualAddress: String,
        manualLatitude: Double,
        manualLongitude: Double
    ): Result<Unit> = try {
        db.collection("users").document(userId).update(
            mapOf(
                "locationMode" to locationMode,
                "manualAddress" to manualAddress,
                "manualLatitude" to manualLatitude,
                "manualLongitude" to manualLongitude,
                "locationUpdatedAt" to Timestamp.now()
            )
        ).await()
        Result.success(Unit)
    } catch (e: Exception) {
        Result.failure(e)
    }

    suspend fun removeManualLocation(userId: String): Result<Unit> = try {
        db.collection("users").document(userId).update(
            mapOf(
                "locationMode" to "device",
                "manualAddress" to "",
                "manualLatitude" to 0.0,
                "manualLongitude" to 0.0,
                "locationUpdatedAt" to Timestamp.now()
            )
        ).await()
        Result.success(Unit)
    } catch (e: Exception) {
        Result.failure(e)
    }

    suspend fun updateUserPreferences(userId: String, darkMode: Boolean, notificationsEnabled: Boolean, textSizeLarge: Boolean): Result<Unit> = try {
        db.collection("users").document(userId).update(
            mapOf(
                "darkMode" to darkMode,
                "notificationsEnabled" to notificationsEnabled,
                "textSizeLarge" to textSizeLarge
            )
        ).await()
        Result.success(Unit)
    } catch (e: Exception) {
        Result.failure(e)
    }

    suspend fun toggleFavorite(userId: String, currentFavorites: List<String>, establishmentId: String): Result<List<String>> = try {
        val newFavorites = if (currentFavorites.contains(establishmentId)) {
            currentFavorites - establishmentId
        } else {
            currentFavorites + establishmentId
        }
        db.collection("users").document(userId).update("favorites", newFavorites).await()
        Result.success(newFavorites)
    } catch (e: Exception) {
        Result.failure(e)
    }

    suspend fun createAppointment(appointment: Appointment): Result<Unit> = try {
        if (appointment.patientUid.isBlank()) {
            Result.failure(IllegalStateException("Usuário não autenticado."))
        } else {
            val docRef = db.collection("appointments").document()
            val code = UUID.randomUUID().toString().substring(0, 6).uppercase()
            val newAppt = appointment.copy(
                id = docRef.id,
                code = code,
                status = appointment.status.ifBlank { "Agendado" },
                createdAt = Timestamp.now()
            )
            docRef.set(newAppt).await()
            Result.success(Unit)
        }
    } catch (e: Exception) {
        Result.failure(e)
    }

    suspend fun updateAppointmentStatus(apptId: String, status: String): Result<Unit> = try {
        db.collection("appointments").document(apptId).update("status", status).await()
        Result.success(Unit)
    } catch (e: Exception) {
        Result.failure(e)
    }

    suspend fun createOrder(order: Order): Result<Unit> = try {
        val docRef = db.collection("orders").document()
        val tracking = "SP-" + UUID.randomUUID().toString().substring(0, 8).uppercase()
        val newOrder = order.copy(id = docRef.id, trackingCode = tracking, createdAt = Timestamp.now())
        docRef.set(newOrder).await()
        Result.success(Unit)
    } catch (e: Exception) {
        Result.failure(e)
    }

    suspend fun saveMedicament(medicament: Medicament): Result<Unit> = try {
        val docRef = if (medicament.id.isBlank()) db.collection("medicaments").document() else db.collection("medicaments").document(medicament.id)
        val medToSave = medicament.copy(id = docRef.id)
        docRef.set(medToSave).await()
        Result.success(Unit)
    } catch (e: Exception) {
        Result.failure(e)
    }
}
