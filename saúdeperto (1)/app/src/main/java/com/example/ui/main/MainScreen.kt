package com.example.ui.main

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import com.example.ui.tabs.*

sealed class MainTab(val route: String, val title: String, val icon: ImageVector) {
    object Map : MainTab("map", "Mapa", Icons.Default.Map)
    object Medicaments : MainTab("medicaments", "Medicamentos", Icons.Default.MedicalServices)
    object Appointments : MainTab("appointments", "Agendamentos", Icons.Default.CalendarMonth)
    object History : MainTab("history", "Histórico", Icons.Default.History)
    object Profile : MainTab("profile", "Perfil", Icons.Default.Person)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(
    viewModel: MainViewModel,
    onOpenEstablishmentPanel: () -> Unit,
    onLogout: () -> Unit
) {
    val tabs = listOf(
        MainTab.Map,
        MainTab.Medicaments,
        MainTab.Appointments,
        MainTab.History,
        MainTab.Profile
    )

    var currentTab by remember { mutableStateOf<MainTab>(MainTab.Map) }

    LaunchedEffect(Unit) {
        viewModel.syncUserSession()
    }

    Scaffold(
        bottomBar = {
            NavigationBar(
                containerColor = MaterialTheme.colorScheme.surface
            ) {
                tabs.forEach { tab ->
                    NavigationBarItem(
                        icon = { Icon(tab.icon, contentDescription = tab.title) },
                        label = { Text(tab.title) },
                        selected = currentTab == tab,
                        onClick = { currentTab = tab }
                    )
                }
            }
        }
    ) { padding ->
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            when (currentTab) {
                MainTab.Map -> MapTab(
                    viewModel = viewModel,
                    onBookAppointment = { est ->
                        viewModel.selectEstablishmentForBooking(est)
                        currentTab = MainTab.Appointments
                    }
                )
                MainTab.Medicaments -> MedicamentsTab(viewModel = viewModel)
                MainTab.Appointments -> AppointmentsTab(
                    viewModel = viewModel,
                    onOpenMap = { currentTab = MainTab.Map }
                )
                MainTab.History -> HistoryTab(viewModel = viewModel)
                MainTab.Profile -> ProfileTab(
                    viewModel = viewModel,
                    onOpenEstablishmentPanel = onOpenEstablishmentPanel,
                    onLogout = onLogout
                )
            }
        }
    }
}
