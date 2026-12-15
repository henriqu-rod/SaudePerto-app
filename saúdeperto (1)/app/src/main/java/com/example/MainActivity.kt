package com.example

import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.*
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.example.data.SaudeRepository
import com.example.ui.auth.AuthScreen
import com.example.ui.auth.AuthViewModel
import com.example.ui.establishment.EstablishmentDashboardScreen
import com.example.ui.main.MainScreen
import com.example.ui.main.MainViewModel
import com.example.ui.theme.SaudePertoTheme
import com.example.ui.welcome.WelcomeScreen
import com.google.android.gms.maps.MapsInitializer
import com.google.firebase.Firebase
import com.google.firebase.auth.auth

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        try {
            MapsInitializer.initialize(applicationContext, MapsInitializer.Renderer.LATEST) { renderer ->
                Log.d("MainActivity", "Google Maps SDK initialized with renderer: $renderer")
            }
        } catch (e: Exception) {
            Log.e("MainActivity", "Failed to initialize Google Maps SDK", e)
        }

        val repository = SaudeRepository(this)
        val currentUser = Firebase.auth.currentUser
        val startDestination = if (currentUser != null) "main" else "welcome"

        setContent {
            SaudePertoTheme {
                val navController = rememberNavController()
                val authViewModel: AuthViewModel = viewModel()
                val mainViewModel: MainViewModel = viewModel()

                NavHost(
                    navController = navController,
                    startDestination = startDestination
                ) {
                    composable("welcome") {
                        WelcomeScreen(
                            onNavigateToLogin = { registering ->
                                authViewModel.toggleMode(registering)
                                navController.navigate("auth")
                            }
                        )
                    }
                    composable("auth") {
                        AuthScreen(
                            viewModel = authViewModel,
                            repository = repository,
                            onAuthSuccess = {
                                navController.navigate("main") {
                                    popUpTo("welcome") { inclusive = true }
                                }
                            }
                        )
                    }
                    composable("main") {
                        MainScreen(
                            viewModel = mainViewModel,
                            onOpenEstablishmentPanel = {
                                navController.navigate("establishment_dashboard")
                            },
                            onLogout = {
                                navController.navigate("welcome") {
                                    popUpTo("main") { inclusive = true }
                                }
                            }
                        )
                    }
                    composable("establishment_dashboard") {
                        EstablishmentDashboardScreen(
                            viewModel = mainViewModel,
                            onBack = { navController.popBackStack() }
                        )
                    }
                }
            }
        }
    }
}
