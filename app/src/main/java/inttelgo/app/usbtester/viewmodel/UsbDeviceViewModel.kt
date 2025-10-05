package inttelgo.app.usbtester.viewmodel

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import inttelgo.app.usbtester.logic.UsbScanState
import inttelgo.app.usbtester.models.UsbDeviceInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class UsbDeviceViewModel(private val context: Context) : ViewModel() {

    companion object {
        private const val TAG = "UsbDeviceViewModel"
        private const val ACTION_USB_PERMISSION = "com.example.usbdevicescanner.USB_PERMISSION"
        private const val ABBOTT_VENDOR_ID = 0x1a61
        private const val OPTIUM_NEO_PRODUCT_ID = 0x3953
        private const val TIMEOUT_MS = 5000
    }

    private val usbManager = context.getSystemService(Context.USB_SERVICE) as UsbManager

    private val _scanState = MutableStateFlow<UsbScanState>(UsbScanState.Idle)
    val scanState: StateFlow<UsbScanState> = _scanState

    private val _devices = MutableStateFlow<List<UsbDeviceInfo>>(emptyList())
    val devices: StateFlow<List<UsbDeviceInfo>> = _devices

    private val _selectedDevice = MutableStateFlow<UsbDeviceInfo?>(null)
    val selectedDevice: StateFlow<UsbDeviceInfo?> = _selectedDevice

    // Estado para los datos del glucómetro
    private val _glucometerData = MutableStateFlow<GlucometerDataState>(GlucometerDataState.Idle)
    val glucometerData: StateFlow<GlucometerDataState> = _glucometerData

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
            _scanState.value = UsbScanState.Error("Este dispositivo no soporta USB Host.")
        } else {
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
                        UsbDeviceInfo.fromUsbDevice(device, hasPermission)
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

    fun requestPermission(deviceInfo: UsbDeviceInfo) {
        viewModelScope.launch {
            try {
                val device = usbManager.deviceList[deviceInfo.deviceName]
                if (device != null) {
                    if (usbManager.hasPermission(device)) {
                        Log.d(TAG, "Ya tiene permisos para: ${device.deviceName}")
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

    fun selectDevice(device: UsbDeviceInfo?) {
        _selectedDevice.value = device
    }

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

                        // Mostrar información de endpoints
                        for (j in 0 until usbInterface.endpointCount) {
                            val endpoint = usbInterface.getEndpoint(j)
                            val direction = if (endpoint.direction == UsbConstants.USB_DIR_IN) "IN" else "OUT"
                            val type = when (endpoint.type) {
                                UsbConstants.USB_ENDPOINT_XFER_CONTROL -> "CONTROL"
                                UsbConstants.USB_ENDPOINT_XFER_BULK -> "BULK"
                                UsbConstants.USB_ENDPOINT_XFER_INT -> "INTERRUPT"
                                UsbConstants.USB_ENDPOINT_XFER_ISOC -> "ISOCHRONOUS"
                                else -> "UNKNOWN"
                            }
                            append("    Endpoint $j: $direction, Type: $type, MaxPacket: ${endpoint.maxPacketSize}\n")
                        }
                    }
                }
            } else {
                "Se requieren permisos para acceder a la información detallada del dispositivo."
            }
        } catch (e: Exception) {
            "Error al obtener detalles del dispositivo: ${e.message}"
        }
    }

    fun isOptiumNeo(deviceInfo: UsbDeviceInfo): Boolean {
        return deviceInfo.vendorId == ABBOTT_VENDOR_ID && deviceInfo.productId == OPTIUM_NEO_PRODUCT_ID
    }

    fun readGlucometerData(deviceInfo: UsbDeviceInfo) {
        viewModelScope.launch(Dispatchers.IO) {
            _glucometerData.value = GlucometerDataState.Reading

            val device = usbManager.deviceList[deviceInfo.deviceName]
            if (device == null || !isOptiumNeo(deviceInfo)) {
                Log.e(TAG, "Dispositivo no encontrado o no es un Optium Neo.")
                _glucometerData.value = GlucometerDataState.Error("Dispositivo no válido")
                return@launch
            }

            if (!usbManager.hasPermission(device)) {
                Log.w(TAG, "No hay permisos para ${device.deviceName}")
                _glucometerData.value = GlucometerDataState.Error("Permisos requeridos")
                withContext(Dispatchers.Main) {
                    requestPermission(deviceInfo)
                }
                return@launch
            }

            var connection: UsbDeviceConnection? = null
            var hidInterface: UsbInterface? = null

            try {
                // Buscar la interfaz HID correcta
                hidInterface = findHidInterface(device)
                if (hidInterface == null) {
                    Log.e(TAG, "No se encontró interfaz HID")
                    _glucometerData.value = GlucometerDataState.Error("Interfaz HID no encontrada")
                    return@launch
                }

                connection = usbManager.openDevice(device)
                if (connection == null) {
                    Log.e(TAG, "No se pudo abrir la conexión con el dispositivo")
                    _glucometerData.value = GlucometerDataState.Error("Error al abrir conexión")
                    return@launch
                }

                // Reclamar la interfaz con force = true
                if (!connection.claimInterface(hidInterface, true)) {
                    Log.e(TAG, "No se pudo reclamar la interfaz")
                    _glucometerData.value = GlucometerDataState.Error("Error al reclamar interfaz")
                    return@launch
                }

                Log.d(TAG, "Interfaz HID reclamada exitosamente")

                // Encontrar endpoints IN y OUT
                val (endpointIn, endpointOut) = findEndpoints(hidInterface)

                if (endpointIn == null) {
                    Log.e(TAG, "No se encontró endpoint IN")
                    _glucometerData.value = GlucometerDataState.Error("Endpoint IN no encontrado")
                    return@launch
                }

                Log.d(TAG, "Endpoints encontrados - IN: ${endpointIn.address}, OUT: ${endpointOut?.address}")

                // --- COMUNICACIÓN CON EL GLUCÓMETRO ---

                // Comando para obtener datos (ejemplo, debes ajustar según protocolo Abbott)
                // Basado en el repo, el protocolo HID del Optium Neo usa comandos específicos
                val commands = listOf(
                    byteArrayOf(0x04, 0x05), // Get Software Version
                    byteArrayOf(0x06, 0x00), // Get Serial Number
                    byteArrayOf(0x03, 0x00)  // Get Records
                )

                for (command in commands) {
                    Log.d(TAG, "Enviando comando: ${command.joinToString { "%02X".format(it) }}")

                    // Enviar comando
                    val sent = if (endpointOut != null) {
                        // Si hay endpoint OUT, usar bulkTransfer
                        connection.bulkTransfer(endpointOut, command, command.size, TIMEOUT_MS)
                    } else {
                        // Si no hay endpoint OUT, usar Control Transfer
                        sendHidReport(connection, hidInterface, command)
                    }

                    if (sent < 0) {
                        Log.e(TAG, "Error al enviar comando: $sent")
                        continue
                    }

                    Log.d(TAG, "Comando enviado exitosamente: $sent bytes")

                    // Leer respuesta
                    val buffer = ByteArray(endpointIn.maxPacketSize)
                    val received = connection.bulkTransfer(endpointIn, buffer, buffer.size, TIMEOUT_MS)

                    if (received > 0) {
                        val responseData = buffer.copyOf(received)
                        Log.i(TAG, "Respuesta recibida: ${responseData.joinToString { "%02X".format(it) }}")

                        // Procesar respuesta según el protocolo Abbott
                        val parsedData = parseOptiumNeoResponse(responseData)
                        _glucometerData.value = GlucometerDataState.Success(parsedData)
                    } else {
                        Log.w(TAG, "No se recibió respuesta o timeout")
                    }

                    // Pequeña pausa entre comandos
                    delay(100)
                }

            } catch (e: Exception) {
                Log.e(TAG, "Error durante la comunicación con el glucómetro", e)
                _glucometerData.value = GlucometerDataState.Error("Error de comunicación: ${e.message}")
            } finally {
                try {
                    hidInterface?.let { connection?.releaseInterface(it) }
                    connection?.close()
                    Log.d(TAG, "Conexión cerrada correctamente")
                } catch (e: Exception) {
                    Log.e(TAG, "Error al cerrar conexión", e)
                }
            }
        }
    }

    private fun findHidInterface(device: UsbDevice): UsbInterface? {
        for (i in 0 until device.interfaceCount) {
            val usbInterface = device.getInterface(i)
            // HID class = 3
            if (usbInterface.interfaceClass == 3) {
                return usbInterface
            }
        }
        // Si no encuentra HID class, intentar con la primera interfaz
        return if (device.interfaceCount > 0) device.getInterface(0) else null
    }

    private fun findEndpoints(usbInterface: UsbInterface): Pair<UsbEndpoint?, UsbEndpoint?> {
        var endpointIn: UsbEndpoint? = null
        var endpointOut: UsbEndpoint? = null

        for (i in 0 until usbInterface.endpointCount) {
            val endpoint = usbInterface.getEndpoint(i)
            when {
                endpoint.direction == UsbConstants.USB_DIR_IN &&
                        (endpoint.type == UsbConstants.USB_ENDPOINT_XFER_INT ||
                                endpoint.type == UsbConstants.USB_ENDPOINT_XFER_BULK) -> {
                    endpointIn = endpoint
                }
                endpoint.direction == UsbConstants.USB_DIR_OUT &&
                        (endpoint.type == UsbConstants.USB_ENDPOINT_XFER_INT ||
                                endpoint.type == UsbConstants.USB_ENDPOINT_XFER_BULK) -> {
                    endpointOut = endpoint
                }
            }
        }

        return Pair(endpointIn, endpointOut)
    }

    private fun sendHidReport(
        connection: UsbDeviceConnection,
        usbInterface: UsbInterface,
        data: ByteArray
    ): Int {
        val requestType = 0x21 // Class | Interface | Host-to-Device
        val request = 0x09     // SET_REPORT
        val value = 0x0200 or (data[0].toInt() and 0xFF) // Report Type Output + Report ID
        val index = usbInterface.id

        return connection.controlTransfer(
            requestType,
            request,
            value,
            index,
            data,
            data.size,
            TIMEOUT_MS
        )
    }

    private fun parseOptiumNeoResponse(data: ByteArray): String {
        // Aquí debes implementar el parser según el protocolo Abbott
        // Este es un ejemplo básico
        return buildString {
            append("Datos recibidos (${data.size} bytes):\n")
            append(data.joinToString(" ") { "%02X".format(it) })
            append("\n\n")

            // Intentar interpretar como ASCII si es posible
            val ascii = data.filter { it in 32..126 }.map { it.toInt().toChar() }.joinToString("")
            if (ascii.isNotEmpty()) {
                append("ASCII: $ascii\n")
            }

            // TODO: Implementar parser específico del protocolo Abbott Optium Neo
            // Basándote en la documentación del dispositivo
        }
    }

    override fun onCleared() {
        super.onCleared()
        try {
            context.unregisterReceiver(usbPermissionReceiver)
        } catch (e: Exception) {
            Log.e(TAG, "Error al desregistrar receiver", e)
        }
    }
}

// Clase para manejar el estado de los datos del glucómetro
sealed class GlucometerDataState {
    object Idle : GlucometerDataState()
    object Reading : GlucometerDataState()
    data class Success(val data: String) : GlucometerDataState()
    data class Error(val message: String) : GlucometerDataState()
}

