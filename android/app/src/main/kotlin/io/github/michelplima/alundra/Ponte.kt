package io.github.michelplima.alundra

/** Funções nativas de psxrecomp/runtime/src/main.cpp. A libmain.so já foi carregada pela SDLActivity. */
object Ponte {
    // Bits do controle do PlayStation (na palavra enviada ao motor, apertado = 0)
    const val SELECT = 0x0001
    const val L3 = 0x0002
    const val START = 0x0008
    const val CIMA = 0x0010
    const val DIREITA = 0x0020
    const val BAIXO = 0x0040
    const val ESQUERDA = 0x0080
    const val L2 = 0x0100
    const val R2 = 0x0200
    const val L1 = 0x0400
    const val R1 = 0x0800
    const val TRIANGULO = 0x1000
    const val BOLA = 0x2000
    const val XIS = 0x4000
    const val QUADRADO = 0x8000

    /** Palavra do controle 1, ou -1 para devolvê-lo ao controle físico. */
    @JvmStatic external fun botoes(palavra: Int)

    /** Se o menu do motor está na tela: ele recebe os toques direto. */
    @JvmStatic external fun menuAberto(): Boolean

    // mods/alundra_painel.c
    /** Copia los 2 MB de RAM de la consola en [destino]. Devuelve los bytes copiados. */
    @JvmStatic external fun copiarMemoria(destino: ByteArray): Int

    /** Lee 16 bits de la RAM de la consola, o -1 si la dirección no vale. */
    @JvmStatic external fun ler16(endereco: Int): Int
}
