package com.example.ui.tabs

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddShoppingCart
import androidx.compose.material.icons.filled.MedicalServices
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.Medicament
import com.example.ui.main.MainViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MedicamentsTab(
    viewModel: MainViewModel
) {
    val medicaments by viewModel.medicaments.collectAsState()
    val currentUser by viewModel.currentUser.collectAsState()
    val cart by viewModel.cart.collectAsState()

    var searchQuery by remember { mutableStateOf("") }
    var showCartDialog by remember { mutableStateOf(false) }
    var fulfillmentType by remember { mutableStateOf("retirada") } // "retirada" ou "entrega"
    var deliveryAddress by remember { mutableStateOf(currentUser?.address ?: "") }
    var checkoutMessage by remember { mutableStateOf("") }

    val filtered = medicaments.filter { med ->
        med.name.contains(searchQuery, ignoreCase = true) ||
                med.category.contains(searchQuery, ignoreCase = true) ||
                med.manufacturer.contains(searchQuery, ignoreCase = true) ||
                med.establishmentName.contains(searchQuery, ignoreCase = true)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Pesquisa de Medicamentos") },
                actions = {
                    IconButton(onClick = { showCartDialog = true }) {
                        BadgedBox(
                            badge = {
                                if (cart.isNotEmpty()) {
                                    Badge { Text("${cart.sumOf { it.quantity }}") }
                                }
                            }
                        ) {
                            Icon(Icons.Default.ShoppingCart, contentDescription = "Carrinho")
                        }
                    }
                }
            )
        },
        floatingActionButton = {
            if (cart.isNotEmpty()) {
                ExtendedFloatingActionButton(
                    onClick = { showCartDialog = true },
                    icon = { Icon(Icons.Default.ShoppingCart, contentDescription = null) },
                    text = { Text("Ver Carrinho (${cart.sumOf { it.quantity }})") }
                )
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
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Buscar remédio por nome, laboratório...") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = "Pesquisar") },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                singleLine = true
            )

            Spacer(modifier = Modifier.height(16.dp))

            if (checkoutMessage.isNotBlank()) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = checkoutMessage,
                        modifier = Modifier.padding(12.dp),
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
                Spacer(modifier = Modifier.height(12.dp))
            }

            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.weight(1f)
            ) {
                items(filtered) { med ->
                    MedicamentCard(
                        medicament = med,
                        onAddToCart = {
                            viewModel.addToCart(med)
                            checkoutMessage = "Adicionado ao carrinho: ${med.name}"
                        }
                    )
                }
            }
        }
    }

    if (showCartDialog) {
        AlertDialog(
            onDismissRequest = { showCartDialog = false },
            title = { Text("Carrinho de Pedidos") },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (cart.isEmpty()) {
                        Text("Seu carrinho está vazio.")
                    } else {
                        cart.forEach { item ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("${item.quantity}x ${item.medicament.name}", fontWeight = FontWeight.SemiBold)
                                Text("R$ %.2f".format(item.medicament.price * item.quantity))
                            }
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Divider()
                        val total = cart.sumOf { it.medicament.price * it.quantity }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Total:", fontWeight = FontWeight.Bold)
                            Text("R$ %.2f".format(total), fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                        }

                        Spacer(modifier = Modifier.height(8.dp))
                        Text("Forma de Retirada:", style = MaterialTheme.typography.labelMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = { fulfillmentType = "retirada" },
                                modifier = Modifier.weight(1f),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    containerColor = if (fulfillmentType == "retirada") MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface
                                )
                            ) {
                                Text("Retirada na Farmácia")
                            }
                            OutlinedButton(
                                onClick = { fulfillmentType = "entrega" },
                                modifier = Modifier.weight(1f),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    containerColor = if (fulfillmentType == "entrega") MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface
                                )
                            ) {
                                Text("Entrega em Casa")
                            }
                        }

                        if (fulfillmentType == "entrega") {
                            Spacer(modifier = Modifier.height(8.dp))
                            OutlinedTextField(
                                value = deliveryAddress,
                                onValueChange = { deliveryAddress = it },
                                label = { Text("Endereço de Entrega") },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
            },
            confirmButton = {
                if (cart.isNotEmpty()) {
                    Button(onClick = {
                        val estId = cart.first().medicament.establishmentId
                        viewModel.checkoutOrder(estId, fulfillmentType, deliveryAddress) { success, msg ->
                            checkoutMessage = msg
                            showCartDialog = false
                        }
                    }) {
                        Text("Confirmar Pedido")
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { showCartDialog = false }) {
                    Text("Fechar")
                }
            }
        )
    }
}

@Composable
fun MedicamentCard(
    medicament: Medicament,
    onAddToCart: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(text = medicament.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    if (medicament.isGeneric) {
                        Badge(containerColor = MaterialTheme.colorScheme.secondaryContainer) {
                            Text("Genérico", modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp), fontSize = 10.sp)
                        }
                    }
                }
                Text(text = "${medicament.dosage} • ${medicament.manufacturer}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (medicament.requiresPrescription) {
                    Text("Requer Receita Médica", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.SemiBold)
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text(text = medicament.establishmentName, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                Spacer(modifier = Modifier.height(4.dp))
                Text(text = "R$ %.2f".format(medicament.price), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            }

            Button(
                onClick = onAddToCart,
                shape = RoundedCornerShape(8.dp)
            ) {
                Icon(Icons.Default.AddShoppingCart, contentDescription = "Adicionar", modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("Pedir")
            }
        }
    }
}
