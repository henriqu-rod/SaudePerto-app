package com.example.ui.tabs

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.Appointment
import com.example.data.SaudeDomainUtils
import com.example.ui.main.MainViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryTab(
    viewModel: MainViewModel
) {
    val appointments by viewModel.appointments.collectAsState()
    val orders by viewModel.orders.collectAsState()

    var statusFilter by remember { mutableStateOf("Todos") }
    var selectedAppointment by remember { mutableStateOf<Appointment?>(null) }
    var statusFeedback by remember { mutableStateOf("") }

    val statusFilters = listOf("Todos", "Agendado", "Concluído", "Cancelado")

    val filteredAppointments = remember(appointments, statusFilter) {
        val sorted = SaudeDomainUtils.sortAppointmentsNewestFirst(appointments)
        if (statusFilter == "Todos") {
            sorted
        } else {
            sorted.filter { SaudeDomainUtils.normalizeAppointmentStatus(it.status) == statusFilter }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Histórico de Atendimentos") },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    titleContentColor = MaterialTheme.colorScheme.onSurface
                )
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .background(MaterialTheme.colorScheme.background)
                .padding(16.dp)
        ) {
            if (statusFeedback.isNotBlank()) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = Color(0xFFCCFBF1)),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = statusFeedback,
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFF115E59),
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = { statusFeedback = "" },
                            modifier = Modifier.size(24.dp)
                        ) {
                            Icon(Icons.Default.Close, contentDescription = "Fechar", modifier = Modifier.size(16.dp))
                        }
                    }
                }
                Spacer(modifier = Modifier.height(10.dp))
            }

            // Status filter chips
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                items(statusFilters) { filter ->
                    FilterChip(
                        selected = statusFilter == filter,
                        onClick = { statusFilter = filter },
                        modifier = Modifier.testTag("history_filter_$filter"),
                        label = { Text(filter, fontSize = 12.sp) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primary,
                            selectedLabelColor = Color.White
                        )
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            if (filteredAppointments.isEmpty() && (statusFilter != "Todos" || orders.isEmpty())) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(24.dp)
                    ) {
                        Icon(
                            Icons.Default.History,
                            contentDescription = null,
                            modifier = Modifier.size(64.dp),
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = if (statusFilter == "Todos") {
                                "Nenhum atendimento registrado no seu histórico ainda."
                            } else {
                                "Nenhum atendimento com status \"$statusFilter\"."
                            },
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Quando você confirmar um agendamento ou pedido de medicamento, ele aparecerá aqui em ordem cronológica.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    if (filteredAppointments.isNotEmpty()) {
                        item {
                            Text(
                                "Atendimentos e Consultas (${filteredAppointments.size})",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        items(filteredAppointments, key = { it.id }) { appt ->
                            val normalizedStatus = SaudeDomainUtils.normalizeAppointmentStatus(appt.status)
                            val badgeBg = when (normalizedStatus) {
                                "Concluído" -> Color(0xFFDCFCE7)
                                "Cancelado" -> Color(0xFFFFE4E6)
                                else -> Color(0xFFCCFBF1)
                            }
                            val badgeText = when (normalizedStatus) {
                                "Concluído" -> Color(0xFF166534)
                                "Cancelado" -> Color(0xFF9F1239)
                                else -> Color(0xFF0F766E)
                            }

                            Card(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { selectedAppointment = appt }
                                    .testTag("history_appointment_card_${appt.id}"),
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                            ) {
                                Column(modifier = Modifier.padding(16.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = appt.establishmentName,
                                            fontWeight = FontWeight.Bold,
                                            style = MaterialTheme.typography.titleMedium,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Badge(containerColor = badgeBg) {
                                            Text(
                                                text = normalizedStatus,
                                                color = badgeText,
                                                fontWeight = FontWeight.Bold,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                            )
                                        }
                                    }

                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = appt.establishmentAddress.ifBlank { "Endereço registrado na unidade" },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )

                                    Spacer(modifier = Modifier.height(6.dp))
                                    Text(
                                        text = "Tipo de atendimento: ${appt.specialty}",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )

                                    Spacer(modifier = Modifier.height(4.dp))
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "${appt.date} às ${appt.time}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.primary,
                                            fontWeight = FontWeight.Bold
                                        )
                                        if (appt.code.isNotBlank()) {
                                            Text(
                                                text = "Cód: ${appt.code}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (statusFilter == "Todos" && orders.isNotEmpty()) {
                        item {
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                "Pedidos de Medicamentos (${orders.size})",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        items(orders, key = { it.id }) { ord ->
                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                            ) {
                                Column(modifier = Modifier.padding(16.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text("Rastreio: ${ord.trackingCode}", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                                        Text("R$ %.2f".format(ord.totalPrice), fontWeight = FontWeight.Bold)
                                    }
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text("Itens: ${ord.itemsSummary}", style = MaterialTheme.typography.bodyMedium)
                                    Text("Tipo: ${ord.fulfillmentType.replaceFirstChar { it.uppercase() }}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text("Status: ${ord.status.replaceFirstChar { it.uppercase() }}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Modal de Detalhes do Atendimento
    selectedAppointment?.let { appt ->
        val normalizedStatus = SaudeDomainUtils.normalizeAppointmentStatus(appt.status)
        AlertDialog(
            onDismissRequest = { selectedAppointment = null },
            title = {
                Text(
                    "Detalhes do Atendimento",
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = appt.establishmentName,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Endereço: ${appt.establishmentAddress.ifBlank { "Não informado" }}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    HorizontalDivider()
                    Text("Tipo de atendimento: ${appt.specialty}", style = MaterialTheme.typography.bodyMedium)
                    Text("Data: ${appt.date}", style = MaterialTheme.typography.bodyMedium)
                    Text("Horário: ${appt.time}", style = MaterialTheme.typography.bodyMedium)
                    Text("Status atual: $normalizedStatus", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                    if (appt.code.isNotBlank()) {
                        Text("Código de registro: ${appt.code}", style = MaterialTheme.typography.bodySmall)
                    }
                    if (appt.notes.isNotBlank()) {
                        Text("Observações: ${appt.notes}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            },
            confirmButton = {
                if (normalizedStatus == "Agendado") {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(
                            onClick = {
                                viewModel.cancelAppointment(appt.id) { success ->
                                    statusFeedback = if (success) "Atendimento cancelado." else "Erro ao atualizar status."
                                    selectedAppointment = null
                                }
                            }
                        ) {
                            Text("Cancelar", color = MaterialTheme.colorScheme.error)
                        }
                        Button(
                            onClick = {
                                viewModel.completeAppointment(appt.id) { success ->
                                    statusFeedback = if (success) "Atendimento concluído." else "Erro ao atualizar status."
                                    selectedAppointment = null
                                }
                            }
                        ) {
                            Text("Concluir")
                        }
                    }
                } else {
                    TextButton(onClick = { selectedAppointment = null }) {
                        Text("Fechar")
                    }
                }
            },
            dismissButton = {
                if (normalizedStatus == "Agendado") {
                    TextButton(onClick = { selectedAppointment = null }) {
                        Text("Fechar")
                    }
                }
            }
        )
    }
}
