#ifndef RESONARE_H
#define RESONARE_H

/*
 * API em C do núcleo, usada pelas camadas de plataforma
 * (JNI no Android, APO no Windows). ABI estável e sem exceções.
 *
 * Threads: as funções resonare_set_* podem ser chamadas de um thread de
 * controle enquanto resonare_process roda no thread de áudio. Elas não alocam
 * memória e o thread de áudio nunca espera por elas. As mudanças são aplicadas
 * com transição suave (sem estalos), no tempo de resonare_set_smoothing_ms.
 * resonare_process e resonare_reset só no thread de áudio.
 */

#include <stddef.h>

#ifdef __cplusplus
extern "C" {
#endif

typedef struct resonare_engine resonare_engine;

typedef enum {
    RESONARE_FILTER_PEAKING = 0,
    RESONARE_FILTER_LOW_SHELF = 1,
    RESONARE_FILTER_HIGH_SHELF = 2,
    RESONARE_FILTER_LOW_PASS = 3,
    RESONARE_FILTER_HIGH_PASS = 4
} resonare_filter_type;

typedef struct {
    int type; /* resonare_filter_type */
    double frequency_hz;
    double gain_db;
    double q;
} resonare_band;

/* Retorna NULL se os parâmetros forem inválidos. */
resonare_engine* resonare_create(double sample_rate, size_t channels);
void resonare_destroy(resonare_engine* engine);

void resonare_set_enabled(resonare_engine* engine, int enabled);
void resonare_set_preamp_db(resonare_engine* engine, double db);
void resonare_set_bands(resonare_engine* engine, const resonare_band* bands, size_t count);
/* Tempo da transição ao mudar parâmetros (padrão 20 ms). 0 = instantâneo. */
void resonare_set_smoothing_ms(resonare_engine* engine, double ms);
void resonare_process(resonare_engine* engine, float* interleaved, size_t frames);
void resonare_reset(resonare_engine* engine);

const char* resonare_version(void);

#ifdef __cplusplus
}
#endif

#endif /* RESONARE_H */
