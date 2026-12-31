package io.github.michelplima.alundra

import android.annotation.SuppressLint
import android.app.Activity
import android.app.Presentation
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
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
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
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
 * La pantalla de abajo de portátiles como la AYN Thor: vida, magia, dinero y objetos, leídos de la RAM de la consola.
 * No acepta el foco, así que el mando sigue siendo del juego.
 */
class PainelInferior private constructor(private val tela: Activity, display: Display, private val edicao: Disco.Edicao?,
    private val imagem: () -> SurfaceView?) : Presentation(tela, display) {

    /**
     * Dónde guarda cada edición los datos. [vida]: la del personaje, con el máximo en +4. [ficha]: magia +4, magia
     * máxima +6, dinero +8, halcones +E y, desde +18, 4 bytes por objeto. [nomes]: los nombres de esos objetos, en el
     * mismo orden y separados por ceros; 0 si no se sabe dónde están.
     */
    private class Mapa(val vida: Int, val ficha: Int, val nomes: Int)

    private val mapa = when(edicao) {
        // Hallado con muestras de la RAM del disco español (vida 10 -> 8, dinero 0 -> 17)
        Disco.Edicao.ES -> Mapa(0x80127D44L.toInt(), 0x801EB82CL.toInt(), 0x801ED2FEL.toInt())
        // USA (Rev 1), de mods/alundra_cheats.c. La Definitive Edition es el mismo programa
        Disco.Edicao.USA, Disco.Edicao.DE_USA, Disco.Edicao.PTBR -> Mapa(0x801AC70CL.toInt(), 0x801DD81CL.toInt(), 0)
        else -> null
    }

    private val relogio = Handler(Looper.getMainLooper())
    private lateinit var espera: Texto
    private lateinit var dados: LinearLayout
    private lateinit var vida: Barra
    private lateinit var magia: Barra
    private lateinit var dinheiro: Texto
    private lateinit var ervas: Texto
    private lateinit var chaves: Texto
    private lateinit var falcoes: Texto
    private lateinit var listas: List<Texto>
    private lateinit var aviso: Texto
    private lateinit var botao: Opcao
    private var amostras = 0
    private var nomes: List<String>? = null
    private var mostrados: List<Int>? = null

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
        fun titulo(id: Int) = Texto(context, u, 9f).apply { text = tela.getString(id); setTextColor(Cores.PEDRA_CLARA) }
        fun LinearLayout.por(v: View, abaixo: Int, altura: Int = WRAP_CONTENT) =
            addView(v, LinearLayout.LayoutParams(MATCH_PARENT, altura).apply { bottomMargin = abaixo * u })

        espera = Texto(context, u, 15f).apply {
            text = tela.getString(if(mapa == null) R.string.painel_sem_mapa else R.string.painel_espera)
            gravity = Gravity.CENTER
        }
        vida = Barra(context, u, tela.getString(R.string.painel_vida), Cores.BRASA)
        magia = Barra(context, u, tela.getString(R.string.painel_magia), Color.rgb(0x38, 0x78, 0xD8))
        val contas = LinearLayout(context)
        fun conta(id: Int): Texto {
            val valor = Texto(context, u, 18f).apply { setTextColor(Cores.DOURADO) }
            contas.addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                por(titulo(id), 2)
                por(valor, 0)
            }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            return valor
        }
        dinheiro = conta(R.string.painel_dinheiro)
        ervas = conta(R.string.painel_ervas)
        chaves = conta(R.string.painel_chaves)
        falcoes = conta(R.string.painel_falcoes)
        val objetos = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        listas = listOf(R.string.painel_armas, R.string.painel_roupa, R.string.painel_objetos).map { id ->
            val lista = Texto(context, u, 12f).apply { setLineSpacing(2f * u, 1f) }
            objetos.por(titulo(id), 2)
            objetos.por(lista, 7)
            lista
        }
        dados = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            por(vida, 6)
            por(magia, 8)
            por(contas, 9)
            if(mapa?.nomes != 0) addView(ScrollView(context).apply { isFocusable = false; addView(objetos) },
                LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        }
        aviso = Texto(context, u, 9f).apply { setTextColor(Cores.PEDRA_CLARA); maxLines = 2 }
        botao = Opcao(context, u).apply {
            text = tela.getString(R.string.painel_amostra)
            gravity = Gravity.CENTER
            setTextColor(Cores.APAGADO)
            setOnClickListener { tomarAmostra() }
        }
        setContentView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = Janela(u)
            setPadding(13 * u, 12 * u, 13 * u, 6 * u)
            addView(FrameLayout(context).apply {
                addView(espera, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
                addView(dados, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            }, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
            addView(LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(aviso, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
                addView(botao, LinearLayout.LayoutParams(WRAP_CONTENT, 28 * u))
            }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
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
        val m = mapa ?: return
        val atual = Ponte.ler16(m.vida)
        val maximo = Ponte.ler16(m.vida + 4)
        // En el título y los vídeos esa memoria tiene otra cosa
        val jogando = maximo in 1..200 && atual in 0..maximo
        dados.visibility = if(jogando) View.VISIBLE else View.GONE
        espera.visibility = if(jogando) View.GONE else View.VISIBLE
        if(!jogando) return
        fun quantos(i: Int) = Ponte.ler16(m.ficha + 0x18 + 4 * i)
        fun Texto.por(novo: String) { if(text.toString() != novo) text = novo }
        vida.por(atual, maximo)
        val magiaMaxima = Ponte.ler16(m.ficha + 6)
        magia.visibility = if(magiaMaxima in 1..99) View.VISIBLE else View.GONE
        magia.por(Ponte.ler16(m.ficha + 4), magiaMaxima)
        dinheiro.por("${Ponte.ler16(m.ficha + 8)}")
        ervas.por("${quantos(ERVAS)}")
        chaves.por("${quantos(CHAVES)}")
        falcoes.por("${Ponte.ler16(m.ficha + 0xE)}")

        if(m.nomes == 0) return
        val agora = List(OBJETOS) { quantos(it) }
        if(agora == mostrados) return
        val textos = nomes ?: lerNomes(m.nomes).also { nomes = it } ?: return
        mostrados = agora
        val grupos = listOf(0..15, 16..29, 30 until OBJETOS)
        for((lista, grupo) in listas.zip(grupos)) {
            val meus = grupo.filter { it !in FORA && agora[it] in 1..99 && textos[it].isNotEmpty() }
            lista.text = if(meus.isEmpty()) "—" else meus.joinToString("  ·  ") {
                // El espacio duro evita que un nombre se parta entre dos líneas
                (textos[it] + if(agora[it] > 1) " ×${agora[it]}" else "").replace(' ', '\u00A0')
            }
        }
    }

    /** Los nombres, tal como los escribe el juego. Devuelve null si ahí no hay nombres (otra copia del disco). */
    private fun lerNomes(inicio: Int): List<String>? {
        val nomes = mutableListOf<String>()
        val texto = StringBuilder()
        var acento = false
        for(i in 0 until 4096) {
            val endereco = inicio + i
            val par = Ponte.ler16(endereco and 1.inv())
            if(par < 0) return null
            val letra = (if(endereco and 1 == 0) par and 0xFF else par shr 8).toChar()
            if(letra.code == 0) {
                nomes += texto.toString().trim()
                texto.clear()
                if(nomes.size == OBJETOS) return nomes.takeIf { it[0] == "Daga" }
            } else if(letra == '}') acento = true
            else {
                texto.append(if(acento) ACENTOS[letra] ?: letra else letra)
                acento = false
            }
        }
        return null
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
        PixelCopy.request(jogo, foto, { r ->
            foto.setHasAlpha(false) // el motor deja en el canal alfa datos suyos, no transparencia
            gravar(nome, ram, foto.takeIf { r == PixelCopy.SUCCESS })
        }, relogio)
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

        // Posiciones en la lista de objetos del juego
        private const val OBJETOS = 89
        private const val ERVAS = 35
        private const val CHAVES = 60
        /** Los que ya tienen su cuenta arriba, y el dinero suelto. */
        private val FORA = setOf(ERVAS, CHAVES, 68, 69, 70, 71, 78)
        /** El juego escribe los acentos como "}" y otra letra. */
        private val ACENTOS = mapOf('Q' to 'á', 'Y' to 'é', ']' to 'í', 'c' to 'ó', 'j' to 'ú', 'a' to 'ñ')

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

/** Una cuenta con puntos, como la vida del juego: llenos los que quedan, huecos los perdidos. */
@SuppressLint("ViewConstructor")
private class Barra(c: Context, private val u: Int, private val nome: String, private val cor: Int) : View(c) {
    private val tinta = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD) }
    private var atual = 0
    private var maximo = 0

    fun por(novo: Int, novoMaximo: Int) {
        if(novo == atual && novoMaximo == maximo) return
        val antes = linhas()
        atual = novo
        maximo = novoMaximo
        if(linhas() != antes) requestLayout()
        invalidate()
    }

    private fun linhas() = max(1, (maximo + POR_LINHA - 1) / POR_LINHA)

    override fun onMeasure(largura: Int, altura: Int) =
        setMeasuredDimension(MeasureSpec.getSize(largura), (22 + 10 * linhas()) * u)

    override fun onDraw(c: Canvas) {
        tinta.style = Paint.Style.FILL
        tinta.textAlign = Paint.Align.LEFT
        tinta.textSize = 9f * u
        tinta.color = Cores.PEDRA_CLARA
        c.drawText(nome, 0f, 14f * u, tinta)
        tinta.textAlign = Paint.Align.RIGHT
        tinta.textSize = 18f * u
        tinta.color = Cores.CREME
        c.drawText("$atual / $maximo", width.toFloat(), 15f * u, tinta)
        val passo = min(10f * u, width.toFloat() / POR_LINHA)
        for(i in 0 until maximo) {
            val x = passo * (i % POR_LINHA + .5f)
            val y = (25f + 10f * (i / POR_LINHA)) * u
            tinta.style = Paint.Style.FILL
            tinta.color = if(i < atual) cor else Cores.PEDRA_ESCURA
            c.drawCircle(x, y, passo * .4f, tinta)
            tinta.style = Paint.Style.STROKE
            tinta.strokeWidth = .7f * u
            tinta.color = if(i < atual) Cores.DOURADO else Cores.PEDRA
            c.drawCircle(x, y, passo * .4f, tinta)
        }
    }

    private companion object { const val POR_LINHA = 25 }
}
