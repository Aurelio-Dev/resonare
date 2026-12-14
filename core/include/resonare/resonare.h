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
    /* Canais em que o filtro age (bit 0 = esquerda, bit 1 = direita). 0 = todos. */
    unsigned channel_mask;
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
 * Clarity: realce de agudos/presença. mode: 0 natural (prateleira suave),
 * 1 brilho (natural + harmônicos, estilo OZone+), 2 presença (faixa em volta
 * de frequency_hz, estilo XHiFi). gain_db: 0 a 15. frequency_hz: 1500 a 10000.
 */
void resonare_set_clarity(resonare_engine* engine, int enabled, int mode, double gain_db, double frequency_hz);
/*
 * Otimização para o alto-falante do celular: corta abaixo de cutoff_hz
 * (80 a 300 Hz, 24 dB/oitava), põe no lugar um grave virtual (harmônicos;
 * virtual_bass de 0 a 1) e, com protect != 0, abaixa os graves logo acima do
 * corte quando passariam de -9 dBFS.
 */
void resonare_set_speaker(resonare_engine* engine, int enabled, double cutoff_hz, double virtual_bass, int protect);
/*
 * Volume de saída (-30 a +12 dB) e balanço (-1 = só esquerda, 0 = centro,
 * +1 = só direita). Entra antes do limitador: volume acima de 0 dB é segurado
 * pelo teto se o limitador estiver ligado.
 */
void resonare_set_output(resonare_engine* engine, double gain_db, double balance);
/* Redução atual da proteção do alto-falante, em dB (<= 0). Qualquer thread. */
float resonare_speaker_protection_db(const resonare_engine* engine);
/*
 * Crossfeed para fone (estilo bs2b): mistura em cada canal uma cópia sem
 * agudos do canal oposto. cutoff_hz: 300 a 1000 Hz. feed_db: 1 a 15 dB de
 * separação (menos = mais mistura). Só faz efeito em estéreo.
 */
void resonare_set_crossfeed(resonare_engine* engine, int enabled, double cutoff_hz, double feed_db);
/*
 * Volume uniforme (nivelador): mede o volume em LUFS (ITU-R BS.1770) e leva o
 * ganho devagar até target_db (-30 a -6 LUFS). Sobe no máximo max_gain_db (0 a
 * 18), desce no máximo 12 dB. speed_db_per_s: 0,5 a 20 dB/s para subir (desce
 * 4x mais rápido). window: 0 = momentânea (400 ms, reage rápido), 1 = curta
 * (3 s, "entre músicas": não mexe na dinâmica de cada faixa).
 */
void resonare_set_leveler(resonare_engine* engine, int enabled, double target_db, double max_gain_db,
                          double speed_db_per_s, int window);
/* Volume medido pelo nivelador (LUFS, na janela escolhida). -70 = silêncio ou desligado. */
float resonare_leveler_loudness_lufs(const resonare_engine* engine);
/*
 * Realce de diálogo: realce de presença no centro (amount 0 a 1 = 0 a +9 dB)
 * e lados mais baixos (background 0 a 1 = 0 a ~-8 dB). adaptive: só age
 * quando detecta fala no centro.
 */
void resonare_set_dialogue(resonare_engine* engine, int enabled, double amount, double background, int adaptive);
/* Realce de diálogo agindo agora: 0 a 1. Qualquer thread. */
float resonare_dialogue_activity(const resonare_engine* engine);
/*
 * Modo jogo (0 a 1 cada): footsteps = presença e transientes dos agudos
 * (passos), boom = compressão dos graves (explosões), quiet = compressão para
 * cima (sons baixos), spatial = lados de médios e agudos (posição).
 */
void resonare_set_game_mode(resonare_engine* engine, int enabled, double footsteps, double boom, double quiet,
                            double spatial);
/* Modo jogo agora, em dB: which 0 = reforço dos passos, 1 = redução dos graves, 2 = reforço dos sons baixos. */
float resonare_game_mode_db(const resonare_engine* engine, int which);
/* Uma banda do compressor multibanda. */
typedef struct {
    double threshold_db; /* -60 a 0 dBFS */
    double ratio;        /* 1 a 20 */
    double gain_db;      /* compensação, -12 a +18 dB */
} resonare_compressor_band;
#define RESONARE_COMPRESSOR_BANDS 3
/*
 * Compressor multibanda de 3 bandas (graves | médios | agudos), cruzamentos
 * Linkwitz-Riley em low_crossover_hz (60 a 800) e high_crossover_hz
 * (1000 a 8000). bands: RESONARE_COMPRESSOR_BANDS itens, dos graves aos agudos.
 */
void resonare_set_compressor(resonare_engine* engine, int enabled, double low_crossover_hz,
                             double high_crossover_hz, double attack_ms, double release_ms,
                             const resonare_compressor_band* bands);
/*
 * Convolver (resposta ao impulso, arquivos .irs/.wav). mix: 0 (só original) a
 * 1 (só convolvido). gain_db: -24 a +24 dB no som convolvido. cross_channel:
 * 0 a 1, quanto do outro canal entra na convolução (1 = mono). Sem latência.
 */
void resonare_set_convolver(resonare_engine* engine, int enabled, double mix, double gain_db,
                            double cross_channel);
/*
 * Troca a resposta ao impulso: amostras float intercaladas, channels = 1, 2 ou
 * 4 (true stereo: E->E, E->D, D->E, D->D), na taxa sample_rate (reamostrada
 * para a do motor). frames = 0 tira a IR. Aloca e prepara no thread que chama
 * (thread de controle); o áudio troca com crossfade.
 * Retorna 0 (ok), -1 (IR inválida ou em silêncio), -2 (número de canais não
 * suportado) ou -3 (sem memória).
 */
int resonare_set_convolver_impulse(resonare_engine* engine, const float* interleaved, size_t frames,
                                   size_t channels, double sample_rate);
/* Duração da IR atual em quadros, na taxa do motor (0 = nenhuma). */
size_t resonare_convolver_length(const resonare_engine* engine);
/*
 * Surround virtual para fone: duas caixas de som virtuais na frente do
 * ouvinte, com HRTF e sala. mix: 0 (só original) a 1 (só virtualizado).
 * gain_db: -12 a +12 dB no som virtualizado. Só faz efeito em estéreo.
 */
void resonare_set_surround(resonare_engine* engine, int enabled, double mix, double gain_db);
/*
 * Geometria do surround. source: 0 = modelo de cabeça (sem arquivo), 1 = HRTF
 * carregada com resonare_set_surround_hrtf. angle_deg: 10 a 90 (meia-abertura
 * das caixas). distance_m: 0,5 a 5. room_size: 0 (pequena) a 1 (grande).
 * reverb: 0 (sem sala) a 1. Monta a resposta ao impulso no thread que chama
 * (thread de controle; alguns ms). Retorna 0, -1 (inválido), -3 (sem memória)
 * ou -4 (source = 1 sem HRTF carregada: o surround passa o som como está).
 */
int resonare_set_surround_design(resonare_engine* engine, int source, double angle_deg, double distance_m,
                                 double room_size, double reverb);
/*
 * HRTF medida (ex.: lida de um arquivo SOFA). positions: count triplas
 * (azimute em graus, 0 = frente, 90 = esquerda; elevação em graus; distância
 * em m). left/right: count * length amostras. count = 0 tira a HRTF.
 * Thread de controle. Retorna 0, -1 (inválida) ou -3 (sem memória).
 */
int resonare_set_surround_hrtf(resonare_engine* engine, const float* positions, const float* left,
                               const float* right, size_t count, size_t length, double sample_rate);
/* Duração da IR atual do surround em quadros (0 = nenhuma). */
size_t resonare_surround_length(const resonare_engine* engine);
/*
 * Imagem estéreo: largura dos lados (0 = mono, 1 = original, 2 = o dobro) em
 * três faixas, separadas em low_crossover_hz (60 a 500) e high_crossover_hz
 * (1500 a 10000). O centro não muda. Só faz efeito em estéreo.
 */
void resonare_set_stereo_image(resonare_engine* engine, int enabled, double low_width, double mid_width,
                               double high_width, double low_crossover_hz, double high_crossover_hz);
/*
 * Correlação entre os canais na saída (últimos ~300 ms): +1 = mono, 0 = sem
 * relação, negativo = fase invertida. 1 em silêncio. Qualquer thread.
 */
float resonare_stereo_correlation(const resonare_engine* engine);
/*
 * Grave psicoacústico: gera harmônicos (do 2º até harmonics, 2 a 5) dos
 * graves abaixo de cutoff_hz (40 a 250). intensity: 0 a 1 (volume dos
 * harmônicos). original_level: 0 a 1, quanto do grave original fica (0 = tira,
 * para alto-falante pequeno).
 */
void resonare_set_psycho_bass(resonare_engine* engine, int enabled, double cutoff_hz, double intensity,
                              int harmonics, double original_level);
/*
 * Simulador de válvula. drive: 0 a 1 ("calor", até 24 dB de pré-ganho).
 * character: 0 macio, 1 quente, 2 rasgado, 3 duplo. mix: 0 a 1. bias: -1 a +1 (ajuste
 * fino do viés; + = mais harmônicos pares). tone_db: -6 a +6 (agudos depois
 * da válvula). auto_gain: 1 = volume automático.
 */
void resonare_set_tube(resonare_engine* engine, int enabled, double drive, int character, double mix, double bias,
                       double tone_db, int auto_gain);
/* Pico de entrada recente do simulador de válvula (linear; 0 = desligado). Qualquer thread. */
float resonare_tube_input_peak(const resonare_engine* engine);
/*
 * Nível da 2ª, 3ª, 4ª e 5ª harmônicas em relação à fundamental (dB; -120 =
 * nada), com os ajustes atuais da válvula, para um seno de pico amplitude
 * (linear). out recebe 4 valores. Conta pura: qualquer thread.
 */
void resonare_tube_harmonics(const resonare_engine* engine, double amplitude, float* out);
/*
 * Ajustes do caráter Duplo da válvula (character = 3 em resonare_set_tube):
 * density e air de 0 a 1. Chamar depois de resonare_set_tube.
 */
void resonare_set_tube_dual(resonare_engine* engine, double density, double air);
/*
 * Gravador de fita. drive: 0 a 1 (saturação, até 20 dB). speed: 0 = 19 cm/s,
 * 1 = 38 cm/s, 2 = 76 cm/s. mix: 0 a 1. bump: 0 a 2 (inchaço do grave).
 * treble: -1 a +1 (corte dos agudos uma oitava abaixo/acima). wow: 0 a 1
 * (oscilação). hiss: 0 a 1 (chiado). auto_gain: 1 = volume automático.
 */
void resonare_set_tape(resonare_engine* engine, int enabled, double drive, int speed, double mix, double bump,
                       double treble, double wow, double hiss, int auto_gain);
/* Pico de entrada recente do gravador de fita (linear; 0 = desligado). Qualquer thread. */
float resonare_tape_input_peak(const resonare_engine* engine);
/*
 * Medidor da fita para um seno de pico amplitude: out[0] = compressão (dB,
 * <= 0), out[1] = harmônicos (2ª a 5ª somadas, dB em relação à fundamental).
 */
void resonare_tape_meter(const resonare_engine* engine, double amplitude, float* out);

/* Uma banda da saturação do EQ. type = resonare_filter_type; kind: 0 válvula, 1 fita. */
typedef struct {
    int type;
    double frequency_hz;
    double q;
    double gain_db;
    double amount; /* 0 a 1 */
    int kind;
} resonare_saturation_band;
/*
 * Saturação por banda do EQ (até 16 bandas). dose: 0 a 1,5 (multiplica todas).
 * mix: 0 a 1. auto_gain: 1 = compensar volume. oversampling: 2 ou 4.
 * character: -1 (mais ímpares) a +1 (mais pares). before_gain: 1 = a
 * quantidade vale para o som antes do ganho da banda.
 */
void resonare_set_eq_saturation(resonare_engine* engine, int enabled, const resonare_saturation_band* bands,
                                size_t count, double dose, double mix, int auto_gain, int oversampling,
                                double character, int before_gain);
/* Harmônicos criados por uma banda no último bloco (dBFS; -100 = nada). Qualquer thread. */
float resonare_eq_saturation_db(const resonare_engine* engine, size_t band);
/*
 * Extensão de espectro: recria os agudos acima de start_hz (2000 a 16000) a
 * partir da oitava de baixo. auto_start = 1 detecta o corte do codec e começa
 * em corte/2 (sem corte, usa start_hz). intensity: 0 a 1. harmonics: 2 a 4.
 * smooth: 0 a 1 (passa-baixa que suaviza o chiado).
 */
void resonare_set_spectrum_extension(resonare_engine* engine, int enabled, int auto_start, double start_hz,
                                     double intensity, int harmonics, double smooth);
/* Corte detectado na música, em Hz (0 = sem corte ou medindo). Qualquer thread. */
float resonare_spectrum_cutoff_hz(const resonare_engine* engine);
/* Onde os agudos recriados começam agora, em Hz (0 = desligado). Qualquer thread. */
float resonare_spectrum_start_hz(const resonare_engine* engine);
/* Compressor FET (uma banda). */
typedef struct {
    int enabled;
    double threshold_db; /* -60 a 0 */
    double ratio;        /* 1 a 20 */
    int all_buttons;     /* 1 = "Tudo" (20:1, joelho largo, saturação) */
    double knee_db;      /* 0 a 24 */
    int auto_knee;
    double attack_ms;    /* 0,02 a 80 */
    int auto_attack;
    double release_ms;   /* 20 a 1500 */
    int auto_release;
    double makeup_db;    /* 0 a 24 */
    int auto_gain;
    int detection;       /* 0 pico, 1 equilibrado, 2 média (RMS) */
    int no_clip;
    double mix;          /* 0 a 1 (compressão paralela) */
} resonare_fet_compressor;
void resonare_set_fet_compressor(resonare_engine* engine, const resonare_fet_compressor* params);
/* Maior redução do compressor FET no último bloco, em dB (<= 0). Qualquer thread. */
float resonare_fet_reduction_db(const resonare_engine* engine);
/* Picos de entrada e saída do compressor FET, em dBFS (-100 = silêncio ou desligado). */
float resonare_fet_input_db(const resonare_engine* engine);
float resonare_fet_output_db(const resonare_engine* engine);
/*
 * Reverberação algorítmica. room_size, amount, damping, width, dry: 0 a 1.
 * pre_delay_ms: 0 a 100. low_cut_hz: 20 a 500 e high_cut_hz: 2000 a 20000
 * (cortes só na reverb). Só estéreo de verdade com 2 canais.
 */
void resonare_set_reverb(resonare_engine* engine, int enabled, double room_size, double amount, double damping,
                         double width, double pre_delay_ms, double dry, double low_cut_hz, double high_cut_hz);
/* Uma banda do EQ dinâmico. */
typedef struct {
    int enabled;
    int type;            /* 0 sino, 1 prateleira de graves, 2 prateleira de agudos */
    double frequency_hz; /* 20 a 20000 */
    double q;            /* 0,3 a 10 (só no sino) */
    double threshold_db; /* -60 a 0 dBFS, nível da faixa */
    double range_db;     /* -18 a +18: negativo corta, positivo reforça */
    double attack_ms;    /* 0,5 a 200 */
    double release_ms;   /* 10 a 2000 */
    int below;           /* 0: age acima do limiar; 1: abaixo */
} resonare_dynamic_band;
#define RESONARE_DYNAMIC_EQ_MAX_BANDS 8
/* EQ dinâmico: até RESONARE_DYNAMIC_EQ_MAX_BANDS bandas, em série. */
void resonare_set_dynamic_eq(resonare_engine* engine, int enabled, const resonare_dynamic_band* bands, size_t count);
/* Ganho atual de uma banda do EQ dinâmico, em dB (0 = parada). Qualquer thread. */
float resonare_dynamic_eq_gain_db(const resonare_engine* engine, size_t band);
/* Banda do EQ espacial: região (frequência e Q), ganho e profundidade. */
typedef struct resonare_spatial_band {
    int enabled;
    double frequency_hz; /* 20 a 20000 */
    double q;            /* 0,3 a 6 */
    double gain_db;      /* -12 a +12 */
    double depth;        /* -1 (perto) a +1 (longe) */
} resonare_spatial_band;
#define RESONARE_SPATIAL_EQ_MAX_BANDS 6
/* EQ espacial: até RESONARE_SPATIAL_EQ_MAX_BANDS bandas. Só estéreo (2 canais) na profundidade. */
void resonare_set_spatial_eq(resonare_engine* engine, int enabled, const resonare_spatial_band* bands, size_t count);
/*
 * Sala virtual do "longe" do EQ espacial: 0 = pequena, 1 = média, 2 = grande.
 * Monta a IR (aloca; alguns ms): chamar fora do thread de áudio. Devolve um
 * código de RESONARE_IMPULSE_*.
 */
int resonare_set_spatial_room(resonare_engine* engine, int room);
/* Ganho atual do nivelador em dB. Qualquer thread. */
float resonare_leveler_gain_db(const resonare_engine* engine);
/* Redução de ganho de uma banda do compressor no último bloco, em dB (<= 0). */
float resonare_compressor_reduction_db(const resonare_engine* engine, size_t band);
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
