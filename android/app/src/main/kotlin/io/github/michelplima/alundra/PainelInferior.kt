package io.github.michelplima.alundra

import android.app.Activity
import android.app.Presentation
import android.content.ContentValues
import android.graphics.Bitmap
import android.graphics.Color
import android.hardware.display.DisplayManager
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.Log
import android.view.Display
import android.view.Gravity
import android.view.PixelCopy
import android.view.SurfaceView
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowManager
import android.widget.LinearLayout
import java.io.IOException
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.GZIPOutputStream
import kotlin.concurrent.thread
import kotlin.math.max
import kotlin.math.min

/**
 * La pantalla de abajo de portátiles como la AYN Thor. No acepta el foco, así que el mando sigue siendo del juego.
 * Mientras no se conozcan las direcciones del disco español, sirve para tomar muestras de memoria con las que hallarlas.
 */
class PainelInferior private constructor(private val tela: Activity, display: Display, private val edicao: Disco.Edicao?,
    private val imagem: () -> SurfaceView?) : Presentation(tela, display) {

    /** Dónde guarda el juego cada dato. [jogador] es un puntero a los datos del jugador, con el dinero en +8. */
    private class Mapa(val vida: Int, val maximo: Int, val jogador: Int)

    // USA (Rev 1), de mods/alundra_cheats.c. La Definitive Edition es el mismo programa
    private val mapa = when(edicao) {
        Disco.Edicao.USA, Disco.Edicao.DE_USA, Disco.Edicao.PTBR ->
            Mapa(0x801AC70CL.toInt(), 0x801AC710L.toInt(), 0x80119AE8L.toInt())
        else -> null
    }

    private val relogio = Handler(Looper.getMainLooper())
    private lateinit var vida: Texto
    private lateinit var dinheiro: Texto
    private lateinit var aviso: Texto
    private lateinit var botao: Opcao
    private var amostras = 0

    private val ler = object : Runnable {
        override fun run() {
            mostrarDados()
            relogio.postDelayed(this, 100)
        }
    }

    override fun onCreate(estado: Bundle?) {
        super.onCreate(estado)
        window?.addFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or
            WindowManager.LayoutParams.FLAG_FULLSCREEN)
        setCancelable(false)
        val medidas = resources.displayMetrics
        val u = max(1, min(medidas.widthPixels / 290, medidas.heightPixels / 250))
        vida = Texto(context, u, 20f)
        dinheiro = Texto(context, u, 20f)
        aviso = Texto(context, u, 12f).apply { setTextColor(Cores.DOURADO); setLines(2) }
        botao = Opcao(context, u).apply {
            text = tela.getString(R.string.painel_amostra)
            gravity = Gravity.CENTER
            isActivated = true
            setOnClickListener { tomarAmostra() }
        }
        setContentView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            background = Janela(u)
            setPadding(16 * u, 12 * u, 16 * u, 12 * u)
            fun por(v: Texto, altura: Int = WRAP_CONTENT) =
                addView(v, LinearLayout.LayoutParams(MATCH_PARENT, altura).apply { bottomMargin = 9 * u })
            por(Texto(context, u, 14f).apply { text = tela.getString(R.string.painel_titulo); setTextColor(Cores.PEDRA_CLARA) })
            por(vida)
            por(dinheiro)
            por(Texto(context, u, 11f).apply { text = tela.getString(R.string.painel_ajuda); setTextColor(Color.LTGRAY) })
            por(botao, 38 * u)
            por(aviso)
        })
    }

    override fun onStart() {
        super.onStart()
        relogio.post(ler)
    }

    override fun onStop() {
        relogio.removeCallbacks(ler)
        super.onStop()
    }

    private fun mostrarDados() {
        var textoVida: String? = null
        var textoDinheiro: String? = null
        if(mapa != null) {
            val atual = Ponte.ler16(mapa.vida)
            val maximo = Ponte.ler16(mapa.maximo)
            if(maximo in 1..200 && atual in 0..maximo) textoVida = "$atual / $maximo"
            val baixo = Ponte.ler16(mapa.jogador)
            val alto = Ponte.ler16(mapa.jogador + 2)
            if(alto in 0x8001..0x801F && baixo >= 0) textoDinheiro = Ponte.ler16(((alto shl 16) or baixo) + 8).takeIf { it in 0..9999 }?.toString()
        }
        val falta = if(mapa == null) tela.getString(R.string.painel_localizar) else "—"
        fun Texto.por(novo: String) { if(text.toString() != novo) text = novo }
        vida.por(tela.getString(R.string.painel_vida, textoVida ?: falta))
        dinheiro.por(tela.getString(R.string.painel_dinheiro, textoDinheiro ?: falta))
    }

    /** Guarda en Download/Alundra la RAM comprimida y una foto de la pantalla de arriba, tomadas a la vez. */
    private fun tomarAmostra() {
        if(!botao.isEnabled) return
        botao.isEnabled = false
        val ram = ByteArray(RAM)
        if(Ponte.copiarMemoria(ram) != RAM) return terminar(IOException("RAM"))
        val nome = "alundra-" + (edicao?.name ?: "X").lowercase(Locale.ROOT) + "-" +
            SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(Date())
        val jogo = imagem()
        if(jogo == null || jogo.width <= 0 || jogo.height <= 0 || !jogo.holder.surface.isValid) return gravar(nome, ram, null)
        val foto = Bitmap.createBitmap(jogo.width, jogo.height, Bitmap.Config.ARGB_8888)
        PixelCopy.request(jogo, foto, { r -> gravar(nome, ram, foto.takeIf { r == PixelCopy.SUCCESS }) }, relogio)
    }

    private fun gravar(nome: String, ram: ByteArray, foto: Bitmap?) {
        thread {
            val erro = runCatching {
                arquivo("$nome.ram.gz", "application/gzip") { s -> GZIPOutputStream(s).use { it.write(ram) } }
                if(foto != null) arquivo("$nome.png", "image/png") { s -> foto.compress(Bitmap.CompressFormat.PNG, 100, s) }
            }.exceptionOrNull()
            relogio.post { terminar(erro) }
        }
    }

    private fun terminar(erro: Throwable?) {
        botao.isEnabled = true
        aviso.text = if(erro == null) tela.getString(R.string.painel_salva, ++amostras)
            else tela.getString(R.string.painel_falhou, erro.message ?: erro.javaClass.simpleName)
    }

    private fun arquivo(nome: String, tipo: String, escrever: (OutputStream) -> Unit) {
        val r = tela.contentResolver
        val uri = r.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, nome)
            put(MediaStore.MediaColumns.MIME_TYPE, tipo)
            put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/Alundra")
        }) ?: throw IOException(nome)
        try {
            (r.openOutputStream(uri) ?: throw IOException(nome)).use(escrever)
        } catch(e: Exception) {
            r.delete(uri, null, null)
            throw e
        }
    }

    companion object {
        private const val RAM = 0x200000

        /** Abre el panel si hay otra pantalla. Devuelve null si no la hay o Android no la deja usar. */
        fun abrir(tela: Activity, edicao: Disco.Edicao?, imagem: () -> SurfaceView?): PainelInferior? {
            val telas = tela.getSystemService(DisplayManager::class.java)
            @Suppress("DEPRECATION")
            val doJogo = tela.windowManager.defaultDisplay.displayId
            val outra = (telas.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION) + telas.displays)
                .firstOrNull { it.displayId != doJogo } ?: return null
            return try {
                PainelInferior(tela, outra, edicao, imagem).also { it.show() }
            } catch(e: RuntimeException) { // WindowManager.InvalidDisplayException
                Log.w("Alundra", "segunda pantalla", e)
                null
            }
        }
    }
}
