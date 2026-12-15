package com.example.ui.tabs

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import com.example.data.Establishment
import com.example.data.SaudeDomainUtils
import com.example.ui.main.MainViewModel
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppointmentsTab(
    viewModel: MainViewModel,
    onOpenMap: () -> Unit = {}
) {
    val appointments by viewModel.appointments.collectAsState()
    val establishments by viewModel.establishments.collectAsState()
    val preSelectedEstablishment by viewModel.selectedEstablishmentForBooking.collectAsState()

    var showBookDialog by remember { mutableStateOf(false) }
    var selectedEst by remember { mutableStateOf<Establishment?>(null) }
    var specialtyInput by remember { mutableStateOf(SaudeDomainUtils.SERVICE_TYPES.first()) }
    var dateInput by remember {
        mutableStateOf(SaudeDomainUtils.formatDateMillis(System.currentTimeMillis()))
    }
    var timeInput by remember { mutableStateOf("09:00") }
    var notesInput by remember { mutableStateOf("") }
    var dialogError by remember { mutableStateOf("") }
    var feedbackMessage by remember { mutableStateOf("") }
    var feedbackIsError by remember { mutableStateOf(false) }
    var showDatePicker by remember { mutableStateOf(false) }

    // Pre-fill establishment and open booking modal when navigated from MapTab
    LaunchedEffect(preSelectedEstablishment) {
        val est = preSelectedEstablishment
        if (est != null) {
            selectedEst = est
            specialtyInput = when {
                est.type.contains("Farmácia", ignoreCase = true) -> "Retirada de Medicamentos"
                est.type.contains("Laboratório", ignoreCase = true) -> "Exame Laboratorial"
                est.type.contains("UPA", ignoreCase = true) -> "Pronto Atendimento"
                else -> "Consulta Médica"
            }
            dialogError = ""
            showBookDialog = true
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Agendamentos") },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    titleContentColor = MaterialTheme.colorScheme.onSurface
                )
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = {
                    dialogError = ""
                    if (selectedEst == null && establishments.isNotEmpty()) {
                        selectedEst = establishments.first()
                    }
                    showBookDialog = true
                },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = Color.White,
                modifier = Modifier.testTag("new_appointment_fab")
            ) {
                Icon(Icons.Default.Event, contentDescription = "Novo Agendamento")
                Spacer(modifier = Modifier.width(8.dp))
                Text("Novo Agendamento")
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
            if (feedbackMessage.isNotBlank()) {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = if (feedbackIsError) Color(0xFFFFE4E6) else Color(0xFFCCFBF1)
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = if (feedbackIsError) Icons.Default.ErrorOutline else Icons.Default.CheckCircle,
                            contentDescription = null,
                            tint = if (feedbackIsError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = feedbackMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (feedbackIsError) Color(0xFF9F1239) else Color(0xFF115E59),
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = { feedbackMessage = "" },
                            modifier = Modifier.size(24.dp)
                        ) {
                            Icon(Icons.Default.Close, contentDescription = "Fechar aviso", modifier = Modifier.size(16.dp))
                        }
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
            }

            if (appointments.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(24.dp)
                    ) {
                        Icon(
                            Icons.Default.CalendarMonth,
                            contentDescription = null,
                            modifier = Modifier.size(64.dp),
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            "Nenhum atendimento agendado.",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            "Escolha uma unidade no mapa ou toque em Novo Agendamento para organizar seu atendimento.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        OutlinedButton(
                            onClick = onOpenMap,
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Icon(Icons.Default.Map, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Escolher Unidade no Mapa")
                        }
                    }
                }
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    contentPadding = PaddingValues(bottom = 80.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(appointments, key = { it.id }) { appt ->
                        AppointmentCard(
                            appointment = appt,
                            onComplete = {
                                viewModel.completeAppointment(appt.id) { success ->
                                    feedbackIsError = !success
                                    feedbackMessage = if (success) {
                                        "Atendimento marcado como Concluído."
                                    } else {
                                        "Não foi possível atualizar o atendimento."
                                    }
                                }
                            },
                            onCancel = {
                                viewModel.cancelAppointment(appt.id) { success ->
                                    feedbackIsError = !success
                                    feedbackMessage = if (success) {
                                        "Atendimento marcado como Cancelado."
                                    } else {
                                        "Erro ao cancelar atendimento."
                                    }
                                }
                            }
                        )
                    }
                }
            }
        }
    }

    if (showBookDialog) {
        val availableEstablishments = remember(establishments, selectedEst) {
            val list = establishments.toMutableList()
            val sel = selectedEst
            if (sel != null && list.none { it.id == sel.id && it.name == sel.name }) {
                list.add(0, sel)
            }
            list
        }

        AlertDialog(
            onDismissRequest = {
                showBookDialog = false
                viewModel.selectEstablishmentForBooking(null)
            },
            title = {
                Text(
                    "Solicitar Agendamento",
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        "Estabelecimento de Saúde:",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold
                    )

                    if (availableEstablishments.isEmpty()) {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = Color(0xFFFEF3C7)),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Text(
                                    "Nenhuma unidade carregada no momento. Acesse o Mapa para localizar unidades próximas.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color(0xFF92400E)
                                )
                                TextButton(onClick = {
                                    showBookDialog = false
                                    viewModel.selectEstablishmentForBooking(null)
                                    onOpenMap()
                                }) {
                                    Text("Ir para o Mapa")
                                }
                            }
                        }
                    } else {
                        var expandedEst by remember { mutableStateOf(false) }
                        val estName = selectedEst?.name ?: "Selecione uma unidade..."

                        ExposedDropdownMenuBox(
                            expanded = expandedEst,
                            onExpandedChange = { expandedEst = !expandedEst }
                        ) {
                            OutlinedTextField(
                                value = estName,
                                onValueChange = {},
                                readOnly = true,
                                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expandedEst) },
                                modifier = Modifier
                                    .menuAnchor()
                                    .fillMaxWidth()
                                    .testTag("appointment_establishment_dropdown"),
                                shape = RoundedCornerShape(10.dp)
                            )
                            ExposedDropdownMenu(
                                expanded = expandedEst,
                                onDismissRequest = { expandedEst = false }
                            ) {
                                availableEstablishments.forEach { est ->
                                    DropdownMenuItem(
                                        text = {
                                            Column {
                                                Text(est.name, fontWeight = FontWeight.SemiBold)
                                                Text(
                                                    "${est.type} • ${est.address}",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 1
                                                )
                                            }
                                        },
                                        onClick = {
                                            selectedEst = est
                                            expandedEst = false
                                        }
                                    )
                                }
                            }
                        }

                        selectedEst?.let { est ->
                            if (est.address.isNotBlank()) {
                                Text(
                                    text = "Endereço: ${est.address}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    // Tipo de Atendimento
                    var expandedService by remember { mutableStateOf(false) }
                    ExposedDropdownMenuBox(
                        expanded = expandedService,
                        onExpandedChange = { expandedService = !expandedService }
                    ) {
                        OutlinedTextField(
                            value = specialtyInput,
                            onValueChange = { specialtyInput = it },
                            label = { Text("Tipo de Atendimento") },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expandedService) },
                            modifier = Modifier
                                .menuAnchor()
                                .fillMaxWidth()
                                .testTag("appointment_service_input"),
                            shape = RoundedCornerShape(10.dp),
                            singleLine = true
                        )
                        ExposedDropdownMenu(
                            expanded = expandedService,
                            onDismissRequest = { expandedService = false }
                        ) {
                            SaudeDomainUtils.SERVICE_TYPES.forEach { type ->
                                DropdownMenuItem(
                                    text = { Text(type) },
                                    onClick = {
                                        specialtyInput = type
                                        expandedService = false
                                    }
                                )
                            }
                        }
                    }

                    // Data com seletor de calendário (bloqueia datas passadas)
                    OutlinedTextField(
                        value = dateInput,
                        onValueChange = { dateInput = it },
                        label = { Text("Data (DD/MM/AAAA)") },
                        trailingIcon = {
                            IconButton(onClick = { showDatePicker = true }) {
                                Icon(Icons.Default.CalendarMonth, contentDescription = "Selecionar data no calendário")
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showDatePicker = true }
                            .testTag("appointment_date_input"),
                        shape = RoundedCornerShape(10.dp),
                        singleLine = true
                    )

                    // Horário com sugestões rápidas e entrada direta
                    Text(
                        "Horário:",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(SaudeDomainUtils.TIME_SLOTS) { slot ->
                            FilterChip(
                                selected = timeInput == slot,
                                onClick = { timeInput = slot },
                                label = { Text(slot, fontSize = 12.sp) }
                            )
                        }
                    }

                    OutlinedTextField(
                        value = timeInput,
                        onValueChange = { timeInput = it },
                        label = { Text("Horário escolhido (HH:MM)") },
                        leadingIcon = { Icon(Icons.Default.Schedule, contentDescription = null) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("appointment_time_input"),
                        shape = RoundedCornerShape(10.dp),
                        singleLine = true
                    )

                    OutlinedTextField(
                        value = notesInput,
                        onValueChange = { notesInput = it },
                        label = { Text("Observações (opcional)") },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp)
                    )

                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "Este registro organiza sua solicitação de atendimento no SaúdePerto e não garante confirmação automática no sistema externo da unidade.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(8.dp)
                        )
                    }

                    if (dialogError.isNotBlank()) {
                        Text(
                            text = dialogError,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.testTag("appointment_dialog_error")
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        dialogError = ""
                        viewModel.bookAppointment(
                            establishment = selectedEst,
                            specialty = specialtyInput,
                            date = dateInput,
                            time = timeInput,
                            notes = notesInput
                        ) { success, msg ->
                            if (success) {
                                feedbackIsError = false
                                feedbackMessage = msg
                                notesInput = ""
                                showBookDialog = false
                            } else {
                                dialogError = msg
                            }
                        }
                    },
                    modifier = Modifier.testTag("confirm_appointment_btn")
                ) {
                    Text("Confirmar")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showBookDialog = false
                        viewModel.selectEstablishmentForBooking(null)
                    }
                ) {
                    Text("Cancelar")
                }
            }
        )
    }

    if (showDatePicker) {
        val todayStartUtc = remember {
            val localCal = Calendar.getInstance()
            Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
                clear()
                set(localCal.get(Calendar.YEAR), localCal.get(Calendar.MONTH), localCal.get(Calendar.DAY_OF_MONTH))
            }.timeInMillis
        }
        val datePickerState = rememberDatePickerState(
            initialSelectedDateMillis = todayStartUtc,
            selectableDates = object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long): Boolean {
                    return utcTimeMillis >= todayStartUtc
                }
            }
        )
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        val selectedMillis = datePickerState.selectedDateMillis
                        if (selectedMillis != null) {
                            val utcCal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
                                timeInMillis = selectedMillis
                            }
                            dateInput = String.format(
                                Locale("pt", "BR"),
                                "%02d/%02d/%04d",
                                utcCal.get(Calendar.DAY_OF_MONTH),
                                utcCal.get(Calendar.MONTH) + 1,
                                utcCal.get(Calendar.YEAR)
                            )
                        }
                        showDatePicker = false
                    }
                ) {
                    Text("Confirmar")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) {
                    Text("Cancelar")
                }
            }
        ) {
            DatePicker(state = datePickerState)
        }
    }
}

@Composable
fun AppointmentCard(
    appointment: Appointment,
    onComplete: () -> Unit,
    onCancel: () -> Unit
) {
    val normalizedStatus = SaudeDomainUtils.normalizeAppointmentStatus(appointment.status)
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
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = appointment.establishmentName,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Badge(containerColor = badgeBg) {
                    Text(
                        text = normalizedStatus,
                        color = badgeText,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }

            if (appointment.establishmentAddress.isNotBlank()) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = appointment.establishmentAddress,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Spacer(modifier = Modifier.height(6.dp))
            if (appointment.code.isNotBlank()) {
                Text(
                    text = "Protocolo: ${appointment.code}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Bold
                )
            }
            Text(text = "Atendimento: ${appointment.specialty}", style = MaterialTheme.typography.bodyMedium)
            Text(
                text = "Data e horário: ${appointment.date} às ${appointment.time}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.SemiBold
            )
            if (appointment.notes.isNotBlank()) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "Obs: ${appointment.notes}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (normalizedStatus == "Agendado") {
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(onClick = onComplete) {
                        Text("Marcar Concluído", color = MaterialTheme.colorScheme.secondary)
                    }
                    TextButton(onClick = onCancel) {
                        Text("Cancelar", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
    }
}
