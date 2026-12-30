/* Puente entre la segunda pantalla (PainelInferior.kt) y la RAM de la consola. Solo lee. */
#if defined(__ANDROID__)
#include <jni.h>
#include <stdint.h>
#include <stdlib.h>

/* runtime/src/memory.c: lectura sin efectos secundarios, para depuracion. */
extern int psx_peek_word(uint32_t addr, uint32_t* out);

#define ALU_RAM_BYTES 0x200000u

JNIEXPORT jint JNICALL
Java_io_github_michelplima_alundra_Ponte_copiarMemoria(JNIEnv* env, jclass clase, jbyteArray destino) {
    (void)clase;
    if ((*env)->GetArrayLength(env, destino) < (jsize)ALU_RAM_BYTES) return 0;
    uint32_t* copia = (uint32_t*)malloc(ALU_RAM_BYTES);
    if (!copia) return 0;
    for (uint32_t i = 0; i < ALU_RAM_BYTES / 4u; i++)
        if (!psx_peek_word(0x80000000u + i * 4u, &copia[i])) copia[i] = 0;
    (*env)->SetByteArrayRegion(env, destino, 0, (jsize)ALU_RAM_BYTES, (const jbyte*)copia);
    free(copia);
    return (jint)ALU_RAM_BYTES;
}

JNIEXPORT jint JNICALL
Java_io_github_michelplima_alundra_Ponte_ler16(JNIEnv* env, jclass clase, jint endereco) {
    (void)env; (void)clase;
    const uint32_t a = (uint32_t)endereco;
    uint32_t palabra;
    if ((a & 1u) || a < 0x80000000u || a >= 0x80000000u + ALU_RAM_BYTES || !psx_peek_word(a & ~3u, &palabra)) return -1;
    return (jint)((a & 2u) ? palabra >> 16 : palabra & 0xFFFFu);
}
#endif
typedef int alundra_painel_no_vacio; /* ISO C no admite un archivo vacio */
