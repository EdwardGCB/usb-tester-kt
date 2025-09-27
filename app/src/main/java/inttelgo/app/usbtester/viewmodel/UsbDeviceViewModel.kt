package inttelgo.app.usbtester.viewmodel

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import inttelgo.app.usbtester.logic.UsbScanState
import inttelgo.app.usbtester.models.UsbDeviceInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class UsbDeviceViewModel(private val context: Context) : ViewModel() {

    companion object {
        private const val TAG = "UsbDeviceViewModel"
        private const val ACTION_USB_PERMISSION = "com.example.usbdevicescanner.USB_PERMISSION"
    }
    private val usbManager = context.getSystemService(Context.USB_SERVICE) as UsbManager

    // Mutable State para el estado del escaneo
    private val _scanState = MutableStateFlow<UsbScanState>(UsbScanState.Idle)
    val scanState: StateFlow<UsbScanState> = _scanState

    // LiveData para los dispositivos encontrados
    private val _devices = MutableStateFlow<List<UsbDeviceInfo>>(emptyList())
    val devices: StateFlow<List<UsbDeviceInfo>> = _devices

    // LiveData para dispositivo seleccionado
    private val _selectedDevice = MutableStateFlow<UsbDeviceInfo?>(null)
    val selectedDevice: StateFlow<UsbDeviceInfo?> = _selectedDevice

    // BroadcastReceiver para permisos USB
    private val usbPermissionReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val action = intent.action
            if (ACTION_USB_PERMISSION == action) {
                synchronized(this) {
                    val device: UsbDevice? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        intent.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
                    } else {
                        @Suppress("DEPRECATION")
                        intent.getParcelableExtra(UsbManager.EXTRA_DEVICE)
                    }

                    if (intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)) {
                        device?.let {
                            Log.d(TAG, "Permiso concedido para: ${it.deviceName}")
                            // Actualizar la lista de dispositivos con el permiso concedido
                            scanDevices()
                        }
                    } else {
                        Log.d(TAG, "Permiso denegado para: ${device?.deviceName}")
                    }
                }
            }
        }
    }

    init {
        // Registrar el BroadcastReceiver para permisos USB
        val filter = IntentFilter(ACTION_USB_PERMISSION)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.registerReceiver(usbPermissionReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            ContextCompat.registerReceiver(
                context,
                usbPermissionReceiver,
                filter,
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
        }

        if (!checkUsbHostSupport()) {
            _scanState.value = UsbScanState.Error("Este dispositivo no soporta USB Host. No se pueden detectar dispositivos USB.")
        } else {
            // Escaneo inicial
            scanDevices()
        }
    }

    private fun checkUsbHostSupport(): Boolean {
        return try {
            context.packageManager.hasSystemFeature("android.hardware.usb.host")
        } catch (e: Exception) {
            Log.e(TAG, "Error al verificar soporte USB Host", e)
            false
        }
    }

    /**
     * Escanea los dispositivos USB conectados
     */
    fun scanDevices() {
        viewModelScope.launch {
            _scanState.value = UsbScanState.Scanning

            try {
                val deviceList = withContext(Dispatchers.IO) {
                    val usbDevices = usbManager.deviceList
                    Log.d(TAG, "Dispositivos encontrados: ${usbDevices.size}")

                    usbDevices.values.map { device ->
                        val hasPermission = try {
                            usbManager.hasPermission(device)
                        } catch (e: SecurityException) {
                            Log.w(TAG, "Error de seguridad al verificar permisos para ${device.deviceName}")
                            false
                        }
                        UsbDeviceInfo.fromUsbDevice(device, hasPermission) // ← Pasar hasPermission correctamente
                    }
                }

                _devices.value = deviceList

                when {
                    deviceList.isEmpty() -> {
                        _scanState.value = UsbScanState.NoDevicesFound
                    }
                    else -> {
                        _scanState.value = UsbScanState.Success(deviceList)
                    }
                }

            } catch (e: Exception) {
                Log.e(TAG, "Error al escanear dispositivos", e)
                _scanState.value = UsbScanState.Error("Error al escanear dispositivos: ${e.message}")
            }
        }
    }

    /**
     * Solicita permisos para un dispositivo USB específico
     */
    fun requestPermission(deviceInfo: UsbDeviceInfo) {
        viewModelScope.launch {
            try {
                val device = usbManager.deviceList[deviceInfo.deviceName]
                if (device != null) {
                    if (usbManager.hasPermission(device)) {
                        Log.d(TAG, "Ya tiene permisos para: ${device.deviceName}")
                        // Actualizar la lista
                        scanDevices()
                    } else {
                        Log.d(TAG, "Solicitando permisos para: ${device.deviceName}")
                        val permissionIntent = PendingIntent.getBroadcast(
                            context,
                            0,
                            Intent(ACTION_USB_PERMISSION),
                            PendingIntent.FLAG_UPDATE_CURRENT or
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) PendingIntent.FLAG_IMMUTABLE else 0
                        )
                        usbManager.requestPermission(device, permissionIntent)
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error al solicitar permisos", e)
                _scanState.value = UsbScanState.Error("Error al solicitar permisos: ${e.message}")
            }
        }
    }

    /**
     * Selecciona un dispositivo para mostrar detalles
     */
    fun selectDevice(device: UsbDeviceInfo?) {
        _selectedDevice.value = device
    }

    /**
     * Obtiene información detallada de un dispositivo
     */
    fun getDeviceDetails(deviceInfo: UsbDeviceInfo): String {
        return try {
            val device = usbManager.deviceList[deviceInfo.deviceName]
            if (device != null && usbManager.hasPermission(device)) {
                buildString {
                    append("=== INFORMACIÓN DEL DISPOSITIVO ===\n\n")
                    append("Nombre: ${deviceInfo.getDisplayName()}\n")
                    append("Ruta del dispositivo: ${device.deviceName}\n\n")
                    append("=== IDENTIFICACIÓN ===\n")
                    append("Vendor ID: 0x${deviceInfo.vendorId.toString(16).uppercase()}\n")
                    append("Product ID: 0x${deviceInfo.productId.toString(16).uppercase()}\n")
                    append("Device ID: ${deviceInfo.deviceId}\n")
                    append("Número de serie: ${deviceInfo.serialNumber ?: "No disponible"}\n\n")
                    append("=== ESPECIFICACIONES ===\n")
                    append("Clase: ${deviceInfo.deviceClass}\n")
                    append("Subclase: ${deviceInfo.deviceSubclass}\n")
                    append("Protocolo: ${deviceInfo.deviceProtocol}\n")
                    append("Versión USB: ${deviceInfo.version}\n")
                    append("Número de interfaces: ${deviceInfo.interfaceCount}\n\n")
                    append("=== INTERFACES ===\n")
                    for (i in 0 until device.interfaceCount) {
                        val usbInterface = device.getInterface(i)
                        append("Interface $i:\n")
                        append("  - Clase: ${usbInterface.interfaceClass}\n")
                        append("  - Subclase: ${usbInterface.interfaceSubclass}\n")
                        append("  - Protocolo: ${usbInterface.interfaceProtocol}\n")
                        append("  - Endpoints: ${usbInterface.endpointCount}\n")
                    }
                }
            } else {
                "Se requieren permisos para acceder a la información detallada del dispositivo."
            }
        } catch (e: Exception) {
            "Error al obtener detalles del dispositivo: ${e.message}"
        }
    }
}

