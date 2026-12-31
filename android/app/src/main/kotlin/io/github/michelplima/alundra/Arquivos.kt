package io.github.michelplima.alundra

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import java.io.File
import java.util.Date

/**
 * Pasta de dados do jogo: Android/data/<app>/files. É a "pasta do executável" para o motor (disc/, saves/, mods/,
 * settings.toml), acessível por USB para backup dos saves.
 */
object Arquivos {
    fun pasta(c: Context): File = c.getExternalFilesDir(null) ?: c.filesDir

    fun log(c: Context) = File(pasta(c), "alundra.log")

    /** El fallo de Java o Kotlin que cerró el juego, si lo hubo (lo escribe GameActivity). */
    fun fallo(c: Context) = File(pasta(c), "fallo.txt")

    /** Lo que se guarda para pedir ayuda: versión, aparato, cómo acabaron las últimas partidas y el registro del motor. */
    fun informe(c: Context): String = buildString {
        appendLine("App ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}), ${c.packageName}")
        appendLine("${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
        val edicao = Disco.edicao(c)
        appendLine("Disco: ${edicao?.name ?: "ninguno"}, ${edicao?.let { Disco.bin(c, it).length() } ?: 0} bytes")
        appendLine("Mods: ${File(pasta(c), "mods").list()?.sorted()}")
        appendLine("Informe: ${Date()}")
        if(Build.VERSION.SDK_INT >= 30) runCatching {
            for(s in c.getSystemService(ActivityManager::class.java).getHistoricalProcessExitReasons(null, 0, 6)) {
                appendLine("Cierre: ${Date(s.timestamp)} ${s.processName} motivo=${s.reason} estado=${s.status} ${s.description ?: ""}")
                // En un fallo nativo, Android guarda un volcado binario: bastan sus textos legibles
                if(s.reason == android.app.ApplicationExitInfo.REASON_CRASH_NATIVE) s.traceInputStream?.use { e ->
                    Regex("[\\x20-\\x7E]{6,}").findAll(String(e.readBytes(), Charsets.ISO_8859_1)).take(250).forEach { appendLine("  ${it.value}") }
                }
            }
        }
        appendLine("== fallo")
        appendLine(fallo(c).takeIf { it.isFile }?.readText() ?: "ninguno")
        appendLine("== motor")
        appendLine(log(c).takeIf { it.isFile }?.let { "(${Date(it.lastModified())})\n" + it.readText() } ?: "el motor no llegó a escribir nada")
    }

    /** Copia os dados que vêm no APK (assets/dados) uma vez por versão instalada. */
    fun instalarDados(c: Context) {
        val carimbo = File(pasta(c), ".versao_dos_dados")
        val versao = c.packageManager.getPackageInfo(c.packageName, 0).lastUpdateTime.toString()
        if(carimbo.isFile && carimbo.readText() == versao) return
        File(pasta(c), "mods/bundled").deleteRecursively() // pacotes que saíram do app não ficam para trás
        copiar(c, "dados", pasta(c))
        carimbo.writeText(versao)
    }

    private fun copiar(c: Context, de: String, para: File) {
        val filhos = c.assets.list(de)
        if(!filhos.isNullOrEmpty()) return filhos.forEach { copiar(c, "$de/$it", File(para, it)) }
        // As escolhas do jogador sobrevivem às atualizações
        if(para.name == "state.toml" && para.exists()) return
        para.parentFile?.mkdirs()
        c.assets.open(de).use { e -> para.outputStream().use { e.copyTo(it) } }
    }

    /**
     * Antes de abrir o jogo pelo menu do app: as trapaças começam sempre desligadas. O reinício pelo menu do jogo não
     * passa por aqui, senão nunca daria para ligar uma.
     */
    fun prepararPartida(c: Context) {
        // Sin esto, si el juego no llega a arrancar se vería el registro de la vez anterior
        log(c).delete()
        fallo(c).delete()
        val estado = File(pasta(c), "mods/state.toml")
        if(estado.isFile) {
            var trapaca = false
            val antes = estado.readLines()
            val depois = antes.map { linha ->
                if(linha.startsWith("[[")) trapaca = false
                if(linha.startsWith("id = \"cheat")) trapaca = true
                if(trapaca && linha.startsWith("enabled = true")) "enabled = false" else linha
            }
            if(depois != antes) estado.writeText(depois.joinToString("\n", postfix = "\n"))
        }
        // O menu do jogo é em português; nos outros idiomas ele começa em inglês
        val idioma = File(pasta(c), "ui_language.txt")
        if(!idioma.exists() && !Idioma.portugues()) idioma.writeText(if(Idioma.espanhol()) "es\n" else "en\n")
    }
}
