package com.example.ui.establishment

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.Appointment
import com.example.data.Medicament
import com.example.ui.main.MainViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EstablishmentDashboardScreen(
    viewModel: MainViewModel,
    onBack: () -> Unit
) {
    val establishmentAppointments by viewModel.establishmentAppointments.collectAsState()
    val medicaments by viewModel.medicaments.collectAsState()

    var selectedTab by remember { mutableStateOf(0) } // 0: Agendamentos, 1: Estoque de Medicamentos
    var message by remember { mutableStateOf("") }

    var showAddMedDialog by remember { mutableStateOf(false) }
    var newMedName by remember { mutableStateOf("") }
    var newMedDosage by remember { mutableStateOf("") }
    var newMedPrice by remember { mutableStateOf("") }
    var newMedCategory by remember { mutableStateOf("Geral") }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Painel do Estabelecimento") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "Voltar")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    titleContentColor = MaterialTheme.colorScheme.onPrimaryContainer
                )
            )
        },
        floatingActionButton = {
            if (selectedTab == 1) {
                FloatingActionButton(onClick = { showAddMedDialog = true }) {
                    Icon(Icons.Default.Add, contentDescription = "Adicionar Medicamento")
                }
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .background(MaterialTheme.colorScheme.background)
                .padding(16.dp)
        ) {
            Text(
                text = "UBS Central SaúdePerto — Gestão Administrativa",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(12.dp))

            TabRow(selectedTabIndex = selectedTab) {
                Tab(selected = selectedTab == 0, onClick = { selectedTab = 0 }, text = { Text("Consultas (${establishmentAppointments.size})") })
                Tab(selected = selectedTab == 1, onClick = { selectedTab = 1 }, text = { Text("Estoque (${medicaments.size})") })
            }

            Spacer(modifier = Modifier.height(16.dp))

            if (message.isNotBlank()) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(text = message, modifier = Modifier.padding(12.dp))
                }
                Spacer(modifier = Modifier.height(12.dp))
            }

            if (selectedTab == 0) {
                if (establishmentAppointments.isEmpty()) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("Nenhum agendamento pendente para esta unidade.")
                    }
                } else {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        items(establishmentAppointments) { appt ->
                            EstablishmentAppointmentCard(
                                appointment = appt,
                                onConfirm = {
                                    viewModel.confirmAppointment(appt.id) { success ->
                                        message = if (success) "Consulta confirmada!" else "Erro ao confirmar."
                                    }
                                },
                                onCancel = {
                                    viewModel.cancelAppointment(appt.id) { success ->
                                        message = if (success) "Consulta cancelada." else "Erro ao cancelar."
                                    }
                                }
                            )
                        }
                    }
                }
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(medicaments) { med ->
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                        ) {
                            Column(modifier = Modifier.padding(16.dp)) {
                                Text(med.name, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                                Text("${med.dosage} • ${med.manufacturer}", style = MaterialTheme.typography.bodySmall)
                                Text("Preço: R$ %.2f".format(med.price), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
                                Text("Categoria: ${med.category}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddMedDialog) {
        AlertDialog(
            onDismissRequest = { showAddMedDialog = false },
            title = { Text("Cadastrar Novo Medicamento") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = newMedName,
                        onValueChange = { newMedName = it },
                        label = { Text("Nome do Medicamento") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = newMedDosage,
                        onValueChange = { newMedDosage = it },
                        label = { Text("Dosagem / Apresentação") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = newMedPrice,
                        onValueChange = { newMedPrice = it },
                        label = { Text("Preço (R$)") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = newMedCategory,
                        onValueChange = { newMedCategory = it },
                        label = { Text("Categoria") },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    val priceVal = newMedPrice.toDoubleOrNull() ?: 0.0
                    val med = Medicament(
                        establishmentId = "est_4",
                        establishmentName = "Farmácia Popular Bem-Estar",
                        name = newMedName,
                        dosage = newMedDosage,
                        price = priceVal,
                        category = newMedCategory
                    )
                    viewModel.saveMedicament(med) { success ->
                        message = if (success) "Medicamento cadastrado com sucesso!" else "Erro ao cadastrar."
                        showAddMedDialog = false
                    }
                }) {
                    Text("Salvar")
                }
            },
            dismissButton = {
                TextButton(onClick = { showAddMedDialog = false }) {
                    Text("Cancelar")
                }
            }
        )
    }
}

@Composable
fun EstablishmentAppointmentCard(
    appointment: Appointment,
    onConfirm: () -> Unit,
    onCancel: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Paciente: ${appointment.patientName}", fontWeight = FontWeight.Bold)
                if (appointment.code.isNotBlank()) {
                    Text("Cód: ${appointment.code}", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                }
            }
            Text("Especialidade: ${appointment.specialty}", style = MaterialTheme.typography.bodyMedium)
            Text("Data/Hora: ${appointment.date} às ${appointment.time}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
            if (appointment.notes.isNotBlank()) {
                Text("Obs: ${appointment.notes}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text("Status: ${appointment.status}", style = MaterialTheme.typography.bodySmall)

            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onConfirm,
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                ) {
                    Icon(Icons.Default.CheckCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Confirmar")
                }

                OutlinedButton(
                    onClick = onCancel,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.Cancel, contentDescription = null, modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.error)
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Cancelar", color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}
