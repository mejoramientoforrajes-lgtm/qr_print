package org.forrajes.etiquetasqr

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothSocket
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.TextView
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import java.text.DateFormat
import java.util.Date
import java.util.UUID

class MainActivity : Activity() {

    private val sppUuid: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")
    private lateinit var prefs: SharedPreferences

    private lateinit var txtPrinter: TextView
    private lateinit var txtStatus: TextView
    private lateinit var edtContent: EditText
    private lateinit var chkAuto: CheckBox
    private lateinit var chkContinuous: CheckBox
    private lateinit var edtWidth: EditText
    private lateinit var edtHeight: EditText
    private lateinit var edtCopies: EditText
    private lateinit var edtFont: EditText
    private lateinit var btnPrint: Button

    @Volatile private var printing = false
    private var pendingAfterPermission: (() -> Unit)? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        prefs = getSharedPreferences("ajustes", MODE_PRIVATE)

        txtPrinter = findViewById(R.id.txtPrinter)
        txtStatus = findViewById(R.id.txtStatus)
        edtContent = findViewById(R.id.edtContent)
        chkAuto = findViewById(R.id.chkAuto)
        chkContinuous = findViewById(R.id.chkContinuous)
        edtWidth = findViewById(R.id.edtWidth)
        edtHeight = findViewById(R.id.edtHeight)
        edtCopies = findViewById(R.id.edtCopies)
        edtFont = findViewById(R.id.edtFont)
        btnPrint = findViewById(R.id.btnPrint)

        edtWidth.setText(prefs.getString("ancho", "72"))
        edtHeight.setText(prefs.getString("alto", "50"))
        edtCopies.setText(prefs.getString("copias", "1"))
        edtFont.setText(prefs.getString("letra", "26"))
        chkAuto.isChecked = prefs.getBoolean("auto", false)
        chkContinuous.isChecked = prefs.getBoolean("continuo", false)
        showPrinterName()

        findViewById<Button>(R.id.btnPrinter).setOnClickListener { withBtPermission { choosePrinter() } }
        findViewById<Button>(R.id.btnScan).setOnClickListener { scanQr() }
        btnPrint.setOnClickListener { printLabel(edtContent.text.toString()) }
        findViewById<Button>(R.id.btnTest).setOnClickListener {
            printLabel("Prueba ZQ510 - " + DateFormat.getDateTimeInstance().format(Date()))
        }
        chkAuto.setOnCheckedChangeListener { _, v -> prefs.edit().putBoolean("auto", v).apply() }
    }

    // ---------- Permissions ----------
    private fun hasBtPermission(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    private fun withBtPermission(action: () -> Unit) {
        if (hasBtPermission()) { action(); return }
        pendingAfterPermission = action
        requestPermissions(arrayOf(Manifest.permission.BLUETOOTH_CONNECT), 1)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        val action = pendingAfterPermission
        pendingAfterPermission = null
        if (hasBtPermission()) action?.invoke()
        else setStatus("Sin permiso de Bluetooth (\"Dispositivos cercanos\"). Actívalo en Ajustes > Apps > Etiquetas QR.", true)
    }

    private fun adapter(): BluetoothAdapter? = getSystemService(BluetoothManager::class.java)?.adapter

    // ---------- Printer selection ----------
    @SuppressLint("MissingPermission")
    private fun choosePrinter() {
        val ad = adapter()
        if (ad == null) { setStatus("Este celular no tiene Bluetooth.", true); return }
        if (!ad.isEnabled) { setStatus("Activa el Bluetooth del celular y vuelve a intentarlo.", true); return }
        val devices = ad.bondedDevices.toList().sortedBy { it.name ?: "" }
        if (devices.isEmpty()) {
            setStatus("No hay equipos vinculados. Vincula la impresora en Ajustes > Bluetooth y vuelve aquí.", true)
            return
        }
        val names = devices.map { (it.name ?: "Sin nombre") + "\n" + it.address }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Elige la impresora")
            .setItems(names) { _, i ->
                val d = devices[i]
                prefs.edit().putString("mac", d.address).putString("nombre", d.name ?: d.address).apply()
                showPrinterName()
                setStatus("Impresora guardada. Usa \"Imprimir etiqueta de prueba\" para comprobarla.", false)
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun showPrinterName() {
        val name = prefs.getString("nombre", null)
        txtPrinter.text = if (name == null) "Ninguna impresora elegida." else "Impresora: $name"
    }

    // ---------- QR scanning ----------
    private fun scanQr() {
        val options = GmsBarcodeScannerOptions.Builder()
            .setBarcodeFormats(Barcode.FORMAT_QR_CODE)
            .build()
        GmsBarcodeScanning.getClient(this, options).startScan()
            .addOnSuccessListener { barcode ->
                val text = barcode.rawValue ?: ""
                edtContent.setText(text)
                setStatus("QR leído ✔", false)
                if (chkAuto.isChecked) printLabel(text)
            }
            .addOnFailureListener { e -> setStatus("No se pudo leer el QR: ${e.message}", true) }
    }

    // ---------- Printing ----------
    private fun readOptions(): LabelOptions {
        fun num(e: EditText, def: Double) = e.text.toString().replace(',', '.').toDoubleOrNull() ?: def
        prefs.edit()
            .putString("ancho", edtWidth.text.toString())
            .putString("alto", edtHeight.text.toString())
            .putString("copias", edtCopies.text.toString())
            .putString("letra", edtFont.text.toString())
            .putBoolean("continuo", chkContinuous.isChecked)
            .apply()
        return LabelOptions(
            widthMm = num(edtWidth, 72.0).coerceIn(20.0, 80.0),
            heightMm = num(edtHeight, 50.0).coerceIn(15.0, 300.0),
            font = num(edtFont, 26.0).toInt().coerceIn(14, 80),
            copies = num(edtCopies, 1.0).toInt().coerceIn(1, 50),
            continuous = chkContinuous.isChecked,
        )
    }

    private fun printLabel(data: String) {
        if (data.isBlank()) { setStatus("No hay contenido para imprimir.", true); return }
        val mac = prefs.getString("mac", null)
        if (mac == null) { setStatus("Primero elige la impresora.", true); return }
        if (printing) return
        val zpl = try { Zpl.build(data, readOptions()) } catch (e: Exception) { setStatus(e.message ?: "Error", true); return }
        withBtPermission {
            printing = true
            btnPrint.isEnabled = false
            setStatus("Conectando e imprimiendo…", false)
            Thread {
                val error = try { send(mac, zpl.toByteArray(Charsets.UTF_8)); null } catch (e: Exception) { e.message ?: e.toString() }
                runOnUiThread {
                    printing = false
                    btnPrint.isEnabled = true
                    if (error == null) setStatus("Etiqueta enviada ✔", false)
                    else setStatus("No se pudo imprimir: $error\nRevisa que la impresora esté encendida y cerca.", true)
                }
            }.start()
        }
    }

    @SuppressLint("MissingPermission")
    private fun openSocket(device: BluetoothDevice, attempt: Int): BluetoothSocket = when (attempt) {
        0 -> device.createRfcommSocketToServiceRecord(sppUuid)
        1 -> device.createInsecureRfcommSocketToServiceRecord(sppUuid)
        else -> device.javaClass.getMethod("createRfcommSocket", Int::class.javaPrimitiveType)
            .invoke(device, 1) as BluetoothSocket
    }

    @SuppressLint("MissingPermission")
    private fun send(mac: String, bytes: ByteArray) {
        val ad = adapter() ?: throw IllegalStateException("Bluetooth no disponible")
        if (!ad.isEnabled) throw IllegalStateException("El Bluetooth está apagado")
        try { ad.cancelDiscovery() } catch (_: Exception) {}
        val device = ad.getRemoteDevice(mac)
        var last: Exception? = null
        for (attempt in 0 until 3) {
            var socket: BluetoothSocket? = null
            try {
                socket = openSocket(device, attempt)
                socket.connect()
                val out = socket.outputStream
                out.write(bytes)
                out.flush()
                Thread.sleep(1200) // let the printer receive everything before closing
                return
            } catch (e: Exception) {
                last = e
                Thread.sleep(800)
            } finally {
                try { socket?.close() } catch (_: Exception) {}
            }
        }
        throw last ?: IllegalStateException("Error desconocido")
    }

    private fun setStatus(msg: String, error: Boolean) {
        txtStatus.text = msg
        txtStatus.setTextColor(if (error) Color.rgb(0xCF, 0x22, 0x2E) else Color.rgb(0x1A, 0x7F, 0x37))
    }
}
