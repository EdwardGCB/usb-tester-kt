package inttelgo.app.usbtester.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import inttelgo.app.usbtester.components.DeviceCard
import inttelgo.app.usbtester.components.DeviceDetailsDialog
import inttelgo.app.usbtester.logic.UsbScanState
import inttelgo.app.usbtester.viewmodel.UsbDeviceViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UsbScannerScreen(
    viewModel: UsbDeviceViewModel,
    modifier: Modifier = Modifier,
) {
    val scanState by viewModel.scanState.collectAsState()
    val devices by viewModel.devices.collectAsState()
    val selectedDevice by viewModel.selectedDevice.collectAsState()

    val showDetailsDialog = remember { mutableStateOf(false) }

    Column (
        modifier = modifier
            .fillMaxSize()
            .padding(16.dp)
    ) {
        // Header
        Card (
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.primaryContainer
            )
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(
                    imageVector = Icons.Default.Warning,
                    contentDescription = "USB Icon",
                    modifier = Modifier.size(48.dp),
                    tint = MaterialTheme.colorScheme.onPrimaryContainer
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "Escáner de Dispositivos USB",
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Detecta y gestiona dispositivos USB conectados",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.7f),
                    textAlign = TextAlign.Center
                )
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        // Botón principal de escaneo
        Button (
            onClick = { viewModel.scanDevices() },
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp),
            enabled = scanState != UsbScanState.Scanning,
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.primary
            )
        ) {
            if (scanState == UsbScanState.Scanning) {
                CircularProgressIndicator(
                    modifier = Modifier.size(20.dp),
                    color = MaterialTheme.colorScheme.onPrimary,
                    strokeWidth = 2.dp
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text("Escaneando...")
            } else {
                Icon(
                    imageVector = Icons.Default.Refresh,
                    contentDescription = "Scan",
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "ESCANEAR DISPOSITIVOS",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        // Estado y resultados
        when (scanState) {
            is UsbScanState.Idle -> {
                StatusCard(
                    title = "Listo para escanear",
                    message = "Presiona el botón para buscar dispositivos USB conectados",
                    color = MaterialTheme.colorScheme.surfaceVariant
                )
            }

            is UsbScanState.Scanning -> {
                StatusCard(
                    title = "Escaneando...",
                    message = "Buscando dispositivos USB conectados",
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.1f),
                    showProgress = true
                )
            }

            is UsbScanState.Success -> {
                Text(
                    text = "Dispositivos encontrados (${devices.size})",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(bottom = 8.dp)
                )

                LazyColumn (
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(devices) { device ->
                        DeviceCard(
                            device = device,
                            onDeviceClick = {
                                viewModel.selectDevice(it)
                                showDetailsDialog.value = true
                            },
                            onRequestPermission = { viewModel.requestPermission(it) }
                        )
                    }
                }
            }

            is UsbScanState.NoDevicesFound -> {
                StatusCard(
                    title = "No se encontraron dispositivos",
                    message = "No hay dispositivos USB conectados o no son detectables",
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    icon = Icons.Default.Warning
                )
            }

            is UsbScanState.Error -> {
                StatusCard(
                    title = "Error",
                    message = (scanState as UsbScanState.Error).message,
                    color = MaterialTheme.colorScheme.errorContainer,
                    icon = Icons.Default.Warning
                )
            }

            is UsbScanState.NoPermissions -> {
                StatusCard(
                    title = "Permisos requeridos",
                    message = "Se necesitan permisos para acceder a dispositivos USB",
                    color = MaterialTheme.colorScheme.errorContainer,
                    icon = Icons.Default.Warning
                )
            }
        }
    }

    // Dialog de detalles del dispositivo
    if (showDetailsDialog.value && selectedDevice != null) {
        DeviceDetailsDialog(
            device = selectedDevice!!,
            onDismiss = {
                showDetailsDialog.value = false
                viewModel.selectDevice(null)
            },
            onRequestPermission = { viewModel.requestPermission(it) },
            getDeviceDetails = { viewModel.getDeviceDetails(it) }
        )
    }
}

@Composable
private fun StatusCard(
    title: String,
    message: String,
    color: Color,
    icon: ImageVector? = null,
    showProgress: Boolean = false
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = color)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            if (showProgress) {
                CircularProgressIndicator(
                    modifier = Modifier.size(32.dp),
                    strokeWidth = 3.dp
                )
                Spacer(modifier = Modifier.height(12.dp))
            } else if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    modifier = Modifier.size(32.dp),
                    tint = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(12.dp))
            }

            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(4.dp))

            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f)
            )
        }
    }
}


