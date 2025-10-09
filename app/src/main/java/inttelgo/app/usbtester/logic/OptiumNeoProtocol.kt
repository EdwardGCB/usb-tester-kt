package inttelgo.app.usbtester.logic

import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import android.util.Log
import kotlinx.coroutines.delay

class OptiumNeoProtocol {
    companion object {
        private const val TAG = "OptiumNeoProtocol"

        // Constantes del protocolo
        private const val HID_PACKET_SIZE = 64
        private const val TIMEOUT_MS = 5000
        private const val READ_DELAY_MS = 150L
        private const val COMMAND_DELAY_MS = 300L

        // Comandos HID
        private const val CMD_INIT_1: Byte = 0x01
        private const val CMD_INIT_2: Byte = 0x04
        private const val CMD_INIT_3: Byte = 0x05
        private const val CMD_INIT_4: Byte = 0x15
        private const val CMD_TEXT_REQUEST: Byte = 0x21
        private const val CMD_TEXT_REQUEST_ALT: Byte = 0x60
        private const val CMD_BINARY_REQUEST: Byte = 0x0a
        private const val CMD_ACK_TO_DEVICE: Byte = 0x0d

        // Respuestas del dispositivo
        private const val CMD_TEXT_RESPONSE: Byte = 0x60
        private const val CMD_TEXT_RESPONSE_ALT2: Byte = 0x30  // Variante alternativa del protocolo
        private const val CMD_BINARY_RESPONSE: Byte = 0x0b
        private const val CMD_ACK_FROM_DEVICE: Byte = 0x0c

        // Comandos de texto
        const val TEXT_CMD_SERIAL = "\$serlnum?"
        const val TEXT_CMD_SOFTWARE_VERSION = "\$swver?"
        const val TEXT_CMD_DATE = "\$date?"
        const val TEXT_CMD_TIME = "\$time?"
        const val TEXT_CMD_RESULT = "\$result?"
    }

    private var sequenceRx: Byte = 0
    private var sequenceTx: Byte = 0

    /**
     * Construye un paquete HID
     */
    private fun buildHidPacket(command: Byte, data: ByteArray): ByteArray {
        val packet = ByteArray(HID_PACKET_SIZE)
        packet[0] = command
        packet[1] = data.size.toByte()
        data.copyInto(packet, 2, 0, minOf(data.size, 62))
        return packet
    }

    /**
     * Envía un paquete HID usando Control Transfer
     */
    private fun sendHidReport(
        connection: UsbDeviceConnection,
        interfaceId: Int,
        data: ByteArray
    ): Boolean {
        val requestType = 0x21
        val request = 0x09
        val value = 0x0200

        val result = connection.controlTransfer(
            requestType,
            request,
            value,
            interfaceId,
            data,
            data.size,
            TIMEOUT_MS
        )

        Log.d(TAG, "sendHidReport: ${if (result >= 0) "OK ($result bytes)" else "FAILED ($result)"}")
        return result >= 0
    }

    /**
     * Lee un paquete HID usando Interrupt Transfer
     */
    private fun readHidReport(
        connection: UsbDeviceConnection,
        endpoint: UsbEndpoint
    ): ByteArray? {
        val buffer = ByteArray(HID_PACKET_SIZE)
        val result = connection.bulkTransfer(endpoint, buffer, buffer.size, TIMEOUT_MS)

        if (result > 0) {
            // Log solo en modo verbose para no saturar
            val hexDump = buffer.take(minOf(result, 20)).joinToString(" ") { "%02X".format(it) }
            Log.v(TAG, "readHidReport: $result bytes - $hexDump...")
            return buffer.copyOf(result)
        }

        Log.w(TAG, "readHidReport: Failed or timeout ($result)")
        return null
    }

    /**
     * Envía un ACK al dispositivo
     */
    private suspend fun sendAck(
        connection: UsbDeviceConnection,
        usbInterface: UsbInterface
    ): Boolean {
        sequenceRx = ((sequenceRx + 1) and 0xFF).toByte()

        val ackData = byteArrayOf(sequenceRx, sequenceTx, 0x00, 0x02)
        Log.d(TAG, "Enviando ACK con secuencias Rx=$sequenceRx Tx=$sequenceTx")

        val result = sendHidReport(connection, usbInterface.id, buildHidPacket(CMD_ACK_TO_DEVICE, ackData))
        delay(50)
        return result
    }

    /**
     * Inicializa la comunicación con el dispositivo
     */
    suspend fun initCommunication(
        connection: UsbDeviceConnection,
        usbInterface: UsbInterface,
        endpoint: UsbEndpoint
    ): Boolean {
        Log.d(TAG, "Iniciando comunicación...")

        try {
            sequenceRx = 0
            sequenceTx = 0

            Log.d(TAG, "Paso 1: INIT_1")
            if (!sendHidReport(connection, usbInterface.id, buildHidPacket(CMD_INIT_1, byteArrayOf()))) {
                return false
            }
            delay(READ_DELAY_MS)
            readHidReport(connection, endpoint)

            Log.d(TAG, "Paso 2: ACK inicial")
            if (!sendAck(connection, usbInterface)) {
                return false
            }

            Log.d(TAG, "Paso 3: INIT_2")
            if (!sendHidReport(connection, usbInterface.id, buildHidPacket(CMD_INIT_2, byteArrayOf()))) {
                return false
            }
            delay(READ_DELAY_MS)
            readHidReport(connection, endpoint)

            Log.d(TAG, "Paso 4: INIT_3")
            if (!sendHidReport(connection, usbInterface.id, buildHidPacket(CMD_INIT_3, byteArrayOf()))) {
                return false
            }
            delay(READ_DELAY_MS)
            readHidReport(connection, endpoint)

            Log.d(TAG, "Paso 5: INIT_4")
            if (!sendHidReport(connection, usbInterface.id, buildHidPacket(CMD_INIT_4, byteArrayOf()))) {
                return false
            }
            delay(READ_DELAY_MS)
            readHidReport(connection, endpoint)

            Log.d(TAG, "Comunicación inicializada correctamente")
            return true

        } catch (e: Exception) {
            Log.e(TAG, "Error en initCommunication", e)
            return false
        }
    }

    /**
     * Envía un comando de texto y lee la respuesta
     */
    suspend fun sendTextCommand(
        connection: UsbDeviceConnection,
        usbInterface: UsbInterface,
        endpoint: UsbEndpoint,
        command: String
    ): String? {
        Log.d(TAG, "═══════════════════════════════════")
        Log.d(TAG, "Enviando comando: $command")

        try {
            val commandWithTerminator = "$command\r\n"
            val commandBytes = commandWithTerminator.toByteArray(Charsets.US_ASCII)

            val packet = buildHidPacket(CMD_TEXT_REQUEST, commandBytes)
            if (!sendHidReport(connection, usbInterface.id, packet)) {
                Log.e(TAG, "Error enviando comando")
                return null
            }

            delay(COMMAND_DELAY_MS)

            val response = StringBuilder()
            var attempts = 0
            val maxAttempts = 30
            var cmdComplete = false

            while (attempts < maxAttempts && !cmdComplete) {
                val data = readHidReport(connection, endpoint)

                if (data == null) {
                    attempts++
                    delay(100)
                    continue
                }

                if (data.size >= 2) {
                    val responseType = data[0]
                    var dataLength = data[1].toInt() and 0xFF
                    var dataOffset = 2

                    // Manejar el formato especial con flag 0x85
                    if ((data[1].toInt() and 0x80) != 0) {
                        // Buscar terminadores \r\n para determinar la longitud real
                        dataLength = 0
                        dataOffset = 2

                        for (i in 2 until data.size - 1) {
                            if (data[i] == 0x0D.toByte() && data[i + 1] == 0x0A.toByte()) {
                                dataLength = i - 2 + 2
                                break
                            }
                        }

                        if (dataLength == 0) {
                            dataLength = data.size - 2
                        }
                    }

                    when (responseType) {
                        CMD_TEXT_RESPONSE, CMD_TEXT_RESPONSE_ALT2 -> {
                            if (dataLength > 0 && dataOffset + dataLength <= data.size) {
                                // Extraer solo bytes ASCII válidos (0x20 a 0x7E más \r\n)
                                val validBytes = mutableListOf<Byte>()
                                for (i in dataOffset until minOf(dataOffset + dataLength, data.size)) {
                                    val byte = data[i]
                                    // Aceptar caracteres imprimibles y \r\n
                                    if ((byte >= 0x20 && byte <= 0x7E) || byte == 0x0D.toByte() || byte == 0x0A.toByte()) {
                                        validBytes.add(byte)
                                    }
                                }

                                if (validBytes.isNotEmpty()) {
                                    val payload = String(validBytes.toByteArray(), Charsets.US_ASCII)
                                    response.append(payload)

                                    Log.d(TAG, "Fragmento: $payload")

                                    sendAck(connection, usbInterface)

                                    if (payload.contains("CMD OK") || payload.contains("CMD Fail!")) {
                                        cmdComplete = true
                                        Log.d(TAG, "✓ Comando completado")
                                    }
                                }
                            }
                        }
                        CMD_ACK_FROM_DEVICE -> {
                            Log.v(TAG, "ACK del dispositivo")
                        }
                        else -> {
                            Log.w(TAG, "Tipo no reconocido: 0x${"%02X".format(responseType)}")
                        }
                    }
                }

                attempts++
                if (!cmdComplete) {
                    delay(150)
                }
            }

            val fullResponse = response.toString()
            Log.d(TAG, "Respuesta completa: $fullResponse")

            return if (fullResponse.contains("CMD OK")) {
                parseTextResponse(fullResponse)
            } else {
                Log.e(TAG, "Comando no completado correctamente")
                if (fullResponse.isNotEmpty()) fullResponse else null
            }

        } catch (e: Exception) {
            Log.e(TAG, "Error en sendTextCommand", e)
            return null
        }
    }

    /**
     * Parsea la respuesta de texto y extrae los datos
     */
    private fun parseTextResponse(response: String): String {
        val lines = response.split("\r\n")
        val dataLines = mutableListOf<String>()

        for (line in lines) {
            when {
                line.startsWith("CKSM:") -> continue
                line.startsWith("\nCKSM:") -> continue
                line == "CMD OK" || line == "CMD Fail!" -> continue
                line == "\nCMD OK" || line == "K" -> continue  // Fragmentos del "CMD OK"
                line.trim().isEmpty() -> continue
                else -> dataLines.add(line)
            }
        }

        return dataLines.joinToString("\n")
    }

    /**
     * Lee todos los registros del dispositivo
     */
    suspend fun getAllRecords(
        connection: UsbDeviceConnection,
        usbInterface: UsbInterface,
        endpoint: UsbEndpoint
    ): List<String> {
        Log.d(TAG, "Obteniendo todos los registros...")

        val response = sendTextCommand(connection, usbInterface, endpoint, TEXT_CMD_RESULT)

        return if (response != null && response.isNotEmpty()) {
            val records = response.split("\n").filter { it.trim().isNotEmpty() }
            Log.d(TAG, "Total de registros recibidos: ${records.size}")
            records
        } else {
            Log.e(TAG, "No se recibieron registros")
            emptyList()
        }
    }
}
