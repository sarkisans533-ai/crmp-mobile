package com.crmp.sampmobile

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipInputStream

class LauncherActivity : AppCompatActivity() {

    data class SampServer(val title: String, val ip: String, val port: Int)

    private val serverList = listOf(
        SampServer("StavRP | Мой сервер (Wi-Fi)", "192.168.0.14", 7777),
        SampServer("StavRP | Локальный (PC)", "127.0.0.1", 7777),
        SampServer("СВОЙ IP / ПОРТ (ВРУЧНУЮ)", "192.168.0.14", 7777)
    )

    private lateinit var etNickname: EditText
    private lateinit var spServer: Spinner
    private lateinit var etServerIp: EditText
    private lateinit var etServerPort: EditText
    private lateinit var tvCachePath: TextView
    private lateinit var tvCacheStatus: TextView
    private lateinit var btnPlay: Button
    private lateinit var btnImport: Button

    private val pickFileLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            importGameFilesFromUri(uri)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_launcher)

        etNickname = findViewById(R.id.etNickname)
        spServer = findViewById(R.id.spServer)
        etServerIp = findViewById(R.id.etServerIp)
        etServerPort = findViewById(R.id.etServerPort)
        tvCachePath = findViewById(R.id.tvCachePath)
        tvCacheStatus = findViewById(R.id.tvCacheStatus)
        btnPlay = findViewById(R.id.btnPlay)
        btnImport = findViewById(R.id.btnImportCache)

        prepareSampDirectories()
        loadSavedSettings()
        setupServerSpinner()
        inspectGameCache()

        btnImport.setOnClickListener {
            pickFileLauncher.launch(arrayOf("*/*"))
        }

        btnPlay.setOnClickListener {
            launchSampClient()
        }
    }

    private fun getBaseGameDir(): File {
        return getExternalFilesDir(null) ?: filesDir
    }

    private fun prepareSampDirectories() {
        val baseDir = getBaseGameDir()
        listOf("SAMP", "texdb", "models", "data", "audio", "lib").forEach { folder ->
            val dir = File(baseDir, folder)
            if (!dir.exists()) dir.mkdirs()
        }
    }

    private fun loadSavedSettings() {
        val prefs = getSharedPreferences("stavrp_prefs", MODE_PRIVATE)
        etNickname.setText(prefs.getString("nick", "Sergey_Vartanov"))
        etServerIp.setText(prefs.getString("ip", "192.168.0.14"))
        etServerPort.setText(prefs.getInt("port", 7777).toString())
    }

    private fun setupServerSpinner() {
        val adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            serverList.map { "${it.title} (${it.ip}:${it.port})" }
        )
        spServer.adapter = adapter
        spServer.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, pos: Int, id: Long) {
                if (pos < 2) {
                    etServerIp.setText(serverList[pos].ip)
                    etServerPort.setText(serverList[pos].port.toString())
                }
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
    }

    private fun inspectGameCache() {
        val baseDir = getBaseGameDir()
        tvCachePath.text = "Папка кэша приложения: ${baseDir.absolutePath}"

        val gtasaLib = File(baseDir, "lib/libGTASA.so")
        val gta3Img = File(baseDir, "texdb/gta3.img")
        val sampImg = File(baseDir, "texdb/samp.img")

        val statusLines = StringBuilder()
        statusLines.append("• libsamp.so (движок): встроен в APK [OK]\n")
        statusLines.append(if (gtasaLib.exists()) "• libGTASA.so: НАЙДЕН [OK]\n" else "• libGTASA.so: НЕ НАЙДЕН (нажми «Импорт»)\n")
        statusLines.append(if (gta3Img.exists()) "• texdb/gta3.img: НАЙДЕН [OK]\n" else "• texdb/gta3.img: НЕ НАЙДЕН\n")
        statusLines.append(if (sampImg.exists()) "• texdb/samp.img: НАЙДЕН [OK]" else "• texdb/samp.img: НЕ НАЙДЕН")

        tvCacheStatus.text = statusLines.toString()
    }

    private fun importGameFilesFromUri(uri: Uri) {
        tvCacheStatus.text = "Импорт файлов... Пожалуйста, подождите."
        btnImport.isEnabled = false

        Thread {
            var importedCount = 0
            try {
                val is64 = Build.SUPPORTED_64_BIT_ABIS.isNotEmpty()
                val wantAbi = if (is64) "arm64-v8a" else "armeabi-v7a"
                var gtasaPreferredDone = false

                contentResolver.openInputStream(uri)?.use { input ->
                    ZipInputStream(input).use { zis ->
                        val baseDir = getBaseGameDir()
                        val libDir = File(baseDir, "lib").apply { mkdirs() }
                        val texdbDir = File(baseDir, "texdb").apply { mkdirs() }
                        val buffer = ByteArray(8192)

                        var entry = zis.nextEntry
                        while (entry != null) {
                            val name = entry.name.lowercase()
                            val outFile: File? = when {
                                name.endsWith("libgtasa.so") -> {
                                    val hasAbi = name.contains("arm64-v8a") || name.contains("armeabi-v7a")
                                    val isPreferred = !hasAbi || name.contains(wantAbi)
                                    if (isPreferred && gtasaPreferredDone) {
                                        null
                                    } else {
                                        if (isPreferred) gtasaPreferredDone = true
                                        File(libDir, "libGTASA.so")
                                    }
                                }
                                name.endsWith("gta3.img") -> File(texdbDir, "gta3.img")
                                name.endsWith("gta_int.img") -> File(texdbDir, "gta_int.img")
                                name.endsWith("player.img") -> File(texdbDir, "player.img")
                                name.endsWith("samp.img") -> File(texdbDir, "samp.img")
                                else -> null
                            }

                            if (outFile != null && !entry.isDirectory) {
                                FileOutputStream(outFile).use { fos ->
                                    var len: Int
                                    while (zis.read(buffer).also { len = it } > 0) {
                                        fos.write(buffer, 0, len)
                                    }
                                }
                                importedCount++
                            }
                            zis.closeEntry()
                            entry = zis.nextEntry
                        }
                    }
                }
            } catch (e: Exception) {
                runOnUiThread {
                    Toast.makeText(this, "Ошибка импорта: ${e.message}", Toast.LENGTH_LONG).show()
                    btnImport.isEnabled = true
                    inspectGameCache()
                }
                return@Thread
            }

            runOnUiThread {
                btnImport.isEnabled = true
                inspectGameCache()
                Toast.makeText(this, "Импортировано файлов: $importedCount", Toast.LENGTH_LONG).show()
            }
        }.start()
    }

    private fun writeSampSettingsIni(nick: String, ip: String, port: Int) {
        val iniFile = File(getBaseGameDir(), "SAMP/settings.ini")
        val content = buildString {
            appendLine("[client]")
            appendLine("name=$nick")
            appendLine("version=0.3.7")
            appendLine("timestamp=1")
            appendLine("chat_lines=10")
            appendLine("")
            appendLine("[server]")
            appendLine("host=$ip")
            appendLine("port=$port")
            appendLine("")
            appendLine("[gui]")
            appendLine("Font=Arial.ttf")
            appendLine("FontSize=28.0")
            appendLine("fps_limit=60")
        }
        iniFile.writeText(content)
    }

    private fun launchSampClient() {
        val nick = etNickname.text.toString().trim()
        val ip = etServerIp.text.toString().trim()
        val port = etServerPort.text.toString().trim().toIntOrNull() ?: 7777

        if (!nick.contains("_") || nick.length < 4) {
            Toast.makeText(this, "Ник должен быть формата Name_Surname", Toast.LENGTH_SHORT).show()
            return
        }
        if (ip.isEmpty()) {
            Toast.makeText(this, "Укажите IP сервера", Toast.LENGTH_SHORT).show()
            return
        }

        val baseDir = getBaseGameDir()
        if (!File(baseDir, "lib/libGTASA.so").exists()) {
            Toast.makeText(this, "Сначала импортируйте GTA:SA APK или кэш!", Toast.LENGTH_LONG).show()
            return
        }

        getSharedPreferences("stavrp_prefs", MODE_PRIVATE).edit()
            .putString("nick", nick)
            .putString("ip", ip)
            .putInt("port", port)
            .apply()

        writeSampSettingsIni(nick, ip, port)

        val intent = Intent(this, GameActivity::class.java).apply {
            putExtra("NICK", nick)
            putExtra("IP", ip)
            putExtra("PORT", port)
            putExtra("GAME_DIR", baseDir.absolutePath)
        }
        startActivity(intent)
    }
}