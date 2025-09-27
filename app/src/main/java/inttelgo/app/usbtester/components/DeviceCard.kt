package inttelgo.app.usbtester.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import inttelgo.app.usbtester.models.UsbDeviceInfo
import inttelgo.app.usbtester.ui.theme.UsbGreen
import inttelgo.app.usbtester.ui.theme.UsbOrange

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DeviceCard(
    device: UsbDeviceInfo,
    onDeviceClick: (UsbDeviceInfo) -> Unit,
    onRequestPermission: (UsbDeviceInfo) -> Unit,
    modifier: Modifier = Modifier
) {
    Card (
        onClick = { onDeviceClick(device) },
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 4.dp),
        shape = RoundedCornerShape(12.dp)
    ) {
        Column (
            modifier = Modifier.padding(16.dp)
        ) {
            Row (
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                // Información principal del dispositivo
                Column(
                    modifier = Modifier.weight(1f)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.Lock,
                            contentDescription = "USB Device",
                            modifier = Modifier.size(20.dp),
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = device.getDisplayName(),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }

                    Spacer(modifier = Modifier.height(4.dp))

                    Text(
                        text = "ID: ${device.vendorId.toString(16).uppercase()}:${device.productId.toString(16).uppercase()}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
                    )

                    if (!device.serialNumber.isNullOrBlank()) {
                        Text(
                            text = "S/N: ${device.serialNumber}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
                        )
                    }
                }

                // Estado de permisos
                PermissionChip(
                    hasPermission = device.hasPermission,
                    onRequestPermission = { onRequestPermission(device) }
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Información técnica
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                InfoChip(
                    label = "Clase",
                    value = device.deviceClass.toString()
                )
                InfoChip(
                    label = "Interfaces",
                    value = device.interfaceCount.toString()
                )
                InfoChip(
                    label = "Versión",
                    value = device.version
                )
            }
        }
    }
}

@Composable
private fun PermissionChip(
    hasPermission: Boolean,
    onRequestPermission: () -> Unit
) {
    val (color, textColor, icon, text) = if (hasPermission) {
        listOf(
            UsbGreen.copy(alpha = 0.2f),
            UsbGreen,
            Icons.Default.Lock,
            "Permitido"
        )
    } else {
        listOf(
            UsbOrange.copy(alpha = 0.2f),
            UsbOrange,
            Icons.Default.Lock,
            "Sin permisos"
        )
    }

    if (hasPermission) {
        Surface(
            color = color as Color,
            shape = RoundedCornerShape(16.dp)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = icon as ImageVector,
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                    tint = textColor as Color
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = text as String,
                    fontSize = 12.sp,
                    color = textColor,
                    fontWeight = FontWeight.Medium
                )
            }
        }
    } else {
        Button (
            onClick = onRequestPermission,
            colors = ButtonDefaults.buttonColors(
                containerColor = color as Color,
                contentColor = textColor as Color
            ),
            shape = RoundedCornerShape(16.dp),
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
            modifier = Modifier.height(28.dp)
        ) {
            Icon(
                imageVector = icon as ImageVector,
                contentDescription = null,
                modifier = Modifier.size(14.dp)
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = "Permitir",
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium
            )
        }
    }
}

@Composable
private fun InfoChip(
    label: String,
    value: String
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
        shape = RoundedCornerShape(8.dp)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = label,
                fontSize = 10.sp,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                fontWeight = FontWeight.Medium
            )
            Text(
                text = value,
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.Bold
            )
        }
    }
}


