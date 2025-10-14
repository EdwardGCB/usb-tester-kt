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
import inttelgo.app.usbtester.logic.OptiumNeoParser
import inttelgo.app.usbtester.logic.OptiumNeoProtocol
import inttelgo.app.usbtester.logic.UsbScanState
import inttelgo.app.usbtester.models.UsbDeviceInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.text.get

class UsbDeviceViewModel(private val context: Context) : ViewModel() {

    companion object {
        private const val TAG = "UsbDeviceViewModel"
        private const val ACTION_USB_PERMISSION = "com.example.usbdevicescanner.USB_PERMISSION"
        private const val ABBOTT_VENDOR_ID = 0x1a61
        private const val OPTIUM_NEO_PRODUCT_ID = 0x3850
    }

    private val usbManager = context.getSystemService(Context.USB_SERVICE) as UsbManager

    private val _scanState = MutableStateFlow<UsbScanState>(UsbScanState.Idle)
    val scanState: StateFlow<UsbScanState> = _scanState

    private val _devices = MutableStateFlow<List<UsbDeviceInfo>>(emptyList())
    val devices: StateFlow<List<UsbDeviceInfo>> = _devices

    private val _optiumNeoDevices = MutableStateFlow<Set<String>>(emptySet())
    val optiumNeoDevices: StateFlow<Set<String>> = _optiumNeoDevices

    private val _selectedDevice = MutableStateFlow<UsbDeviceInfo?>(null)
    val selectedDevice: StateFlow<UsbDeviceInfo?> = _selectedDevice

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

                // Actualizar qué dispositivos son Optium Neo
                _optiumNeoDevices.value = deviceList
                    .filter { isOptiumNeo(it) }
                    .map { it.deviceName }
                    .toSet()

                Log.d(TAG, "Dispositivos Optium Neo encontrados: ${_optiumNeoDevices.value}")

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

    fun isOptiumNeo(deviceInfo: UsbDeviceInfo): Boolean {
        val isNeo = deviceInfo.vendorId == ABBOTT_VENDOR_ID &&
                deviceInfo.productId == OPTIUM_NEO_PRODUCT_ID
        Log.v(TAG, "Verificando ${deviceInfo.deviceName}: VID=${deviceInfo.vendorId}, PID=${deviceInfo.productId}, isNeo=$isNeo")
        return isNeo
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

                if (!connection.claimInterface(hidInterface, true)) {
                    Log.e(TAG, "No se pudo reclamar la interfaz")
                    _glucometerData.value = GlucometerDataState.Error("Error al reclamar interfaz")
                    return@launch
                }

                Log.d(TAG, "Interfaz HID reclamada exitosamente")

                val (endpointIn, _) = findEndpoints(hidInterface)
                if (endpointIn == null) {
                    Log.e(TAG, "No se encontró endpoint IN")
                    _glucometerData.value = GlucometerDataState.Error("Endpoint IN no encontrado")
                    return@launch
                }

                Log.d(TAG, "Usando protocolo Optium Neo")

                // Inicializar protocolo
                val protocol = OptiumNeoProtocol()
                if (!protocol.initCommunication(connection, hidInterface, endpointIn)) {
                    _glucometerData.value = GlucometerDataState.Error("Error al inicializar comunicación")
                    return@launch
                }

                delay(500)

                val results = StringBuilder()

                // Obtener información del dispositivo
                results.append(getDeviceInfo(protocol, connection, hidInterface, endpointIn))
                delay(300)

                // Obtener registros de glucosa
                val glucoseData = getGlucoseRecords(protocol, connection, hidInterface, endpointIn)
                results.append(glucoseData)

                if (results.isEmpty()) {
                    _glucometerData.value = GlucometerDataState.Error("No se recibieron datos del dispositivo")
                } else {
                    Log.d(TAG, "╔═══════════════════════════════════╗")
                    Log.d(TAG, "║     LECTURA COMPLETADA           ║")
                    Log.d(TAG, "╚═══════════════════════════════════╝")
                    _glucometerData.value = GlucometerDataState.Success(results.toString())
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

    private suspend fun getDeviceInfo(
        protocol: OptiumNeoProtocol,
        connection: UsbDeviceConnection,
        hidInterface: UsbInterface,
        endpoint: UsbEndpoint
    ): String = buildString {
        // Número de serie
        try {
            val serial = protocol.sendTextCommand(
                connection, hidInterface, endpoint,
                OptiumNeoProtocol.TEXT_CMD_SERIAL
            )
            if (serial != null) {
                append("=== NÚMERO DE SERIE ===\n$serial\n\n")
            }
            delay(300)
        } catch (e: Exception) {
            Log.e(TAG, "Error obteniendo serial", e)
        }

        // Versión del software
        try {
            val version = protocol.sendTextCommand(
                connection, hidInterface, endpoint,
                OptiumNeoProtocol.TEXT_CMD_SOFTWARE_VERSION
            )
            if (version != null) {
                append("=== VERSIÓN DE SOFTWARE ===\n$version\n\n")
            }
            delay(300)
        } catch (e: Exception) {
            Log.e(TAG, "Error obteniendo versión", e)
        }

        // Fecha y hora
        try {
            val date = protocol.sendTextCommand(
                connection, hidInterface, endpoint,
                OptiumNeoProtocol.TEXT_CMD_DATE
            )
            val time = protocol.sendTextCommand(
                connection, hidInterface, endpoint,
                OptiumNeoProtocol.TEXT_CMD_TIME
            )
            if (date != null && time != null) {
                append("=== FECHA Y HORA DEL DISPOSITIVO ===\n$date $time\n\n")
            }
            delay(300)
        } catch (e: Exception) {
            Log.e(TAG, "Error obteniendo fecha/hora", e)
        }
    }

    private suspend fun getGlucoseRecords(
        protocol: OptiumNeoProtocol,
        connection: UsbDeviceConnection,
        hidInterface: UsbInterface,
        endpoint: UsbEndpoint
    ): String = buildString {
        try {
            Log.d(TAG, "╔═══════════════════════════════════╗")
            Log.d(TAG, "║   OBTENIENDO REGISTROS           ║")
            Log.d(TAG, "╚═══════════════════════════════════╝")

            val records = protocol.getAllRecords(connection, hidInterface, endpoint)
            Log.d(TAG, "Total de líneas recibidas: ${records.size}")

            if (records.isNotEmpty()) {
                val stats = OptiumNeoParser.analyzeAllRecords(records)

                append("=== RESUMEN DE REGISTROS ===\n")
                append("Total de registros: ${stats.totalRecords}\n")
                append("├─ Mediciones de paciente: ${stats.glucoseCount}\n")
                append("├─ Mediciones de control: ${stats.glucoseControlCount}\n")
                append("├─ Cambios de hora: ${stats.timeChangeCount}\n")
                append("├─ Cetonas: ${stats.ketoneCount}\n")
                append("└─ Otros: ${stats.otherCount}\n\n")

                val totalGlucoseMeasurements = stats.glucoseCount + stats.glucoseControlCount

                if (totalGlucoseMeasurements > 0) {
                    // Mostrar la medición más reciente destacada
                    stats.latestGlucose?.let { latest ->
                        append("╔═══════════════════════════════════════╗\n")
                        append("║    MEDICIÓN MÁS RECIENTE             ║\n")
                        append("╚═══════════════════════════════════════╝\n\n")
                        append("📅 Fecha: ${latest.timestamp}\n")
                        append("🩸 Glucosa: ${latest.value} mg/dL\n")

                        val hoursAgo = latest.getHoursAgo()
                        if (hoursAgo >= 0) {
                            val timeText = when {
                                hoursAgo < 1 -> "Hace menos de 1 hora"
                                hoursAgo < 24 -> "Hace $hoursAgo hora${if (hoursAgo != 1L) "s" else ""}"
                                else -> {
                                    val days = hoursAgo / 24
                                    "Hace $days día${if (days != 1L) "s" else ""}"
                                }
                            }
                            append("⏰ $timeText\n")
                        }

                        append("📝 Tipo: ${if (latest.isControl) "Solución de control" else "Medición de paciente"}\n")

                        if (latest.isRecent()) {
                            append("✅ Medición reciente (últimas 24 horas)\n")
                        } else if (hoursAgo > 168) { // 7 días
                            append("⚠️ Medición antigua (más de 7 días)\n")
                        }
                        append("\n")
                    }

                    append("=== TODAS LAS MEDICIONES ===\n\n")

                    // Mostrar todas las mediciones (incluyendo controles)
                    var displayCount = 0
                    records.forEach { record ->
                        val glucoseRecord = OptiumNeoParser.parseGlucoseRecord(record)
                        if (glucoseRecord != null) {
                            displayCount++
                            val typeIndicator = if (glucoseRecord.isControl) "🧪" else "🩸"
                            append("$typeIndicator ${glucoseRecord.timestamp} - ${glucoseRecord.value} mg/dL")

                            if (glucoseRecord.isControl) {
                                append(" (Control)")
                            }

                            append("\n")

                            Log.d(TAG, "✓ Glucosa: ${glucoseRecord.timestamp} - ${glucoseRecord.value} mg/dL ${if (glucoseRecord.isControl) "(Control)" else ""}")
                        }
                    }

                    append("\n✅ Total: $displayCount medición${if (displayCount != 1) "es" else ""}\n")

                    if (stats.glucoseControlCount > 0) {
                        append("ℹ️ ${stats.glucoseControlCount} medición${if (stats.glucoseControlCount != 1) "es" else ""} de control incluida${if (stats.glucoseControlCount != 1) "s" else ""}\n")
                    }
                } else {
                    append("═══════════════════════════════════════\n")
                    append("⚠️ NO HAY MEDICIONES DE GLUCOSA\n")
                    append("═══════════════════════════════════════\n\n")

                    if (stats.timeChangeCount > 0) {
                        append("El dispositivo contiene ${stats.timeChangeCount} ")
                        append("cambio${if (stats.timeChangeCount != 1) "s" else ""} de hora.\n\n")
                    }

                    append("Esto puede significar que:\n")
                    append("• No se han realizado mediciones de glucosa\n")
                    append("• Las mediciones fueron borradas del dispositivo\n\n")
                    append("👉 Realiza una medición de glucosa e intenta de nuevo.\n")
                }

                // Log detallado
                Log.d(TAG, "═══ ANÁLISIS DETALLADO ═══")
                records.forEachIndexed { index, record ->
                    Log.v(TAG, "[$index] ${OptiumNeoParser.analyzeRecord(record)}")
                }
            } else {
                append("=== REGISTROS ===\n")
                append("❌ No hay registros en el dispositivo\n\n")
                append("Realiza una medición de glucosa e intenta de nuevo.\n")
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error obteniendo registros", e)
            append("\n❌ Error al obtener registros: ${e.message}\n")
        }
    }

    fun getDeviceDetails(deviceInfo: UsbDeviceInfo): String {
        return try {
            val device = usbManager.deviceList[deviceInfo.deviceName]
            if (device != null && usbManager.hasPermission(device)) {
                buildString {
                    append("=== INFORMACIÓN DEL DISPOSITIVO ===\n\n")
                    append("Nombre: ${deviceInfo.getDisplayName()}\n")
                    append("Ruta: ${device.deviceName}\n\n")
                    append("=== IDENTIFICACIÓN ===\n")
                    append("Vendor ID: 0x${deviceInfo.vendorId.toString(16).uppercase()}\n")
                    append("Product ID: 0x${deviceInfo.productId.toString(16).uppercase()}\n")
                    append("Device ID: ${deviceInfo.deviceId}\n")
                    append("Serial: ${deviceInfo.serialNumber ?: "No disponible"}\n\n")
                    append("=== ESPECIFICACIONES ===\n")
                    append("Clase: ${deviceInfo.deviceClass}\n")
                    append("Subclase: ${deviceInfo.deviceSubclass}\n")
                    append("Protocolo: ${deviceInfo.deviceProtocol}\n")
                    append("Versión USB: ${deviceInfo.version}\n")
                    append("Interfaces: ${deviceInfo.interfaceCount}\n\n")

                    append("=== INTERFACES ===\n")
                    for (i in 0 until device.interfaceCount) {
                        val iface = device.getInterface(i)
                        append("Interface $i:\n")
                        append("  - Clase: ${iface.interfaceClass}\n")
                        append("  - Subclase: ${iface.interfaceSubclass}\n")
                        append("  - Protocolo: ${iface.interfaceProtocol}\n")
                        append("  - Endpoints: ${iface.endpointCount}\n")

                        for (j in 0 until iface.endpointCount) {
                            val ep = iface.getEndpoint(j)
                            val dir = if (ep.direction == UsbConstants.USB_DIR_IN) "IN" else "OUT"
                            val type = when (ep.type) {
                                UsbConstants.USB_ENDPOINT_XFER_CONTROL -> "CONTROL"
                                UsbConstants.USB_ENDPOINT_XFER_BULK -> "BULK"
                                UsbConstants.USB_ENDPOINT_XFER_INT -> "INTERRUPT"
                                UsbConstants.USB_ENDPOINT_XFER_ISOC -> "ISOCHRONOUS"
                                else -> "UNKNOWN"
                            }
                            append("    EP $j: $dir, $type, MaxPacket: ${ep.maxPacketSize}\n")
                        }
                    }
                }
            } else {
                "Se requieren permisos para acceder a la información del dispositivo."
            }
        } catch (e: Exception) {
            "Error al obtener detalles: ${e.message}"
        }
    }

    private fun findHidInterface(device: UsbDevice): UsbInterface? {
        for (i in 0 until device.interfaceCount) {
            val usbInterface = device.getInterface(i)
            if (usbInterface.interfaceClass == 3) { // HID class
                return usbInterface
            }
        }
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

    override fun onCleared() {
        super.onCleared()
        try {
            context.unregisterReceiver(usbPermissionReceiver)
        } catch (e: Exception) {
            Log.e(TAG, "Error al desregistrar receiver", e)
        }
    }
}

sealed class GlucometerDataState {
    object Idle : GlucometerDataState()
    object Reading : GlucometerDataState()
    data class Success(val data: String) : GlucometerDataState()
    data class Error(val message: String) : GlucometerDataState()
}