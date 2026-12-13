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
/*
 * Reforço de graves: soma os graves abaixo de frequency_hz (20 a 500 Hz) com
 * gain_db (0 a 18 dB). dynamic != 0 reduz o reforço quando o grave já vem
 * forte (evita distorção, principalmente em alto-falante pequeno).
 */
void resonare_set_bass(resonare_engine* engine, int enabled, double gain_db, double frequency_hz, int dynamic);
/*
 * Limitador final com antecipação: nenhuma amostra passa de ceiling_db
 * (-24 a 0 dBFS). drive_db (0 a 24 dB) empurra o sinal contra o teto
 * (maximizador). release_ms: 1 a 2000 ms.
 */
void resonare_set_limiter(resonare_engine* engine, int enabled, double drive_db, double ceiling_db,
                          double release_ms);
/* Redução de ganho do limitador no último bloco, em dB (<= 0). Qualquer thread. */
float resonare_limiter_reduction_db(const resonare_engine* engine);
/* Latência fixa do motor em quadros (antecipação do limitador, 1,5 ms). */
size_t resonare_latency_frames(const resonare_engine* engine);
void resonare_process(resonare_engine* engine, float* interleaved, size_t frames);
void resonare_reset(resonare_engine* engine);

const char* resonare_version(void);

#ifdef __cplusplus
}
#endif

#endif /* RESONARE_H */
