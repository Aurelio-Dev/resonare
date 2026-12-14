#pragma once

// Convolver: aplica uma resposta ao impulso (IR) ao som. É o efeito dos
// arquivos .irs do ViPER4Android (e .wav): sala, caixa de som, fone virtual,
// correção feita por medição etc.
//
// Convolução particionada sem latência:
//  - as primeiras 64 amostras da IR são um FIR direto (amostra a amostra);
//  - o resto vai em segmentos FFT de partição uniforme (overlap-save) com
//    blocos de 64, 1024 e 8192 amostras. Cada segmento começa exatamente na
//    posição igual ao próprio bloco, então o atraso natural da FFT é
//    "absorvido" e a soma de tudo fica alinhada com o som original;
//  - o trabalho dos blocos grandes é espalhado: as partições antigas são
//    somadas aos poucos a cada 64 amostras, e no fim do bloco sobra só a
//    partição mais nova. Assim não há picos de CPU a cada 8192 amostras.
//
// Formatos de IR: 1 canal (a mesma IR nos dois lados), 2 canais (esquerda e
// direita) e 4 canais "true stereo", na ordem do ViPER4Android/JamesDSP:
// E->E, E->D, D->E, D->D.
//
// Threads: a IR é preparada (reamostragem, corte do silêncio do fim,
// normalização, FFT das partições) no thread de controle, que entrega um
// objeto pronto ao thread de áudio por um ponteiro atômico. O áudio troca de
// IR com crossfade (sem estalo) e devolve a velha por outra fila atômica para
// o controle apagar. O thread de áudio nunca aloca nem libera memória.

#include <array>
#include <atomic>
#include <cstddef>
#include <cstdint>
#include <memory>
#include <vector>

#include "resonare/fft.hpp"
#include "resonare/ramp.hpp"

namespace resonare {

struct ConvolverParams {
    bool enabled = false;
    double mix = 1.0;           // 0 = só o som original, 1 = só o convolvido
    double gainDb = 0.0;        // ganho do som convolvido, -24 a +24 dB
    double crossChannel = 0.0;  // 0 a 1: quanto do outro canal entra na convolução (1 = mono)
};

// Códigos de retorno de Engine::setConvolverImpulse e do surround (iguais
// aos da API em C).
enum class ImpulseStatus : int {
    Ok = 0,
    Invalid = -1,              // sem amostras, taxa inválida ou IR em silêncio
    UnsupportedChannels = -2,  // só 1, 2 ou 4 canais
    NoMemory = -3,
    NoHrtf = -4,               // surround com HRTF de arquivo, mas nenhuma carregada
};

namespace detail {
// Reamostragem com sinc janelado (thread de controle: aloca).
std::vector<float> resample(const std::vector<float>& in, double fromRate, double toRate);
}  // namespace detail

// Uma IR pronta para tocar, com o estado da convolução. Criada e apagada no
// thread de controle; tick()/reset() no thread de áudio.
class PartitionedConvolver {
public:
    static constexpr std::size_t kHead = 64;
    // Duração máxima aceita (depois de cortar o silêncio do fim).
    static constexpr double kMaxSeconds = 10.0;

    // IR intercalada (irChannels = 1, 2 ou 4). Reamostra para sampleRate,
    // corta o silêncio do fim e normaliza (energia 1 no canal mais forte);
    // gain multiplica depois da normalização.
    static ImpulseStatus create(const float* interleaved, std::size_t frames, std::size_t irChannels,
                                double irSampleRate, double sampleRate, std::size_t channels,
                                std::unique_ptr<PartitionedConvolver>& out, double gain = 1.0);
    // "IR vazia": deixa o som passar como está (usada para tirar a IR).
    static std::unique_ptr<PartitionedConvolver> identity();

    ~PartitionedConvolver();

    bool isIdentity() const { return paths_ == 0; }
    std::size_t length() const { return length_; }
    std::size_t channels() const { return channels_; }

    // Thread de áudio. in/out: channels() valores (1 ou 2).
    void tick(const double* in, double* out);
    void reset();

private:
    struct Segment;
    struct Route {
        std::size_t in = 0, path = 0;
    };

    PartitionedConvolver() = default;
    bool build(const std::vector<std::vector<float>>& paths, std::size_t channels);
    void boundary(Segment& s);
    void slice(Segment& s, std::size_t count);
    void accumulate(Segment& s, std::size_t part, std::size_t ring);

    std::size_t channels_ = 0;
    std::size_t paths_ = 0;
    std::size_t length_ = 0;
    std::array<std::array<Route, 2>, 2> routes_{};
    std::array<std::size_t, 2> routeCount_{};
    // FIR direto das primeiras kHead amostras: taps por caminho e histórico
    // duplicado (2 x kHead) por entrada, para o produto escalar ser contíguo.
    std::vector<float> headTaps_;
    std::vector<float> history_;
    std::size_t histPos_ = 0;
    std::vector<std::unique_ptr<Segment>> segments_;
};

// O convolver dentro do motor: liga/desliga, mistura, ganho, cross-channel e
// a troca de IR com crossfade.
class ConvolverStage {
public:
    ConvolverStage();
    ConvolverStage(const ConvolverStage&) = delete;
    ConvolverStage& operator=(const ConvolverStage&) = delete;
    ~ConvolverStage();

    void prepare(double sampleRate, std::size_t channels);

    // --- Thread de controle ---
    // Prepara a IR e entrega ao thread de áudio. frames = 0 tira a IR.
    // gain: ganho fixo depois da normalização (o surround usa para compensar
    // a soma do som mono das duas caixas).
    ImpulseStatus setImpulse(const float* interleaved, std::size_t frames, std::size_t irChannels,
                             double irSampleRate, double gain = 1.0);
    // Apaga as IRs que o thread de áudio já largou.
    void collectGarbage();
    // Duração (em amostras, na taxa do motor) da última IR entregue. 0 = nenhuma.
    std::size_t impulseLength() const { return impulseLength_.load(std::memory_order_relaxed); }

    // --- Thread de áudio ---
    void setTarget(const ConvolverParams& params, std::size_t rampSamples);
    void beginBlock();
    void tick(double* frame);
    void reset();
    bool active() const { return on_.current != 0.0 || on_.moving(); }
    // Já tem uma IR de verdade tocando (não a vazia)? Só o thread de áudio.
    bool ready() const { return cur_ != nullptr && !cur_->isIdentity(); }

private:
    void retire(PartitionedConvolver* p);
    void run(PartitionedConvolver* conv, const double* in, const double* dry, double gain, double* out);

    double sampleRate_ = 48000.0;
    std::size_t channels_ = 2;  // canais processados (1 ou 2)
    std::size_t xfadeSamples_ = 3840;

    PartitionedConvolver* cur_ = nullptr;
    PartitionedConvolver* prev_ = nullptr;
    PartitionedConvolver* zombie_ = nullptr;
    std::atomic<PartitionedConvolver*> pending_{nullptr};
    std::array<std::atomic<PartitionedConvolver*>, 8> retired_{};
    std::atomic<std::size_t> impulseLength_{0};

    Ramp on_, mix_, gain_, cross_, xfade_;
    // Entrada da IR que acabou de entrar (ou que voltou de desligada) sobe
    // aos poucos: começar a convolução de repente seria um "degrau" no sinal,
    // e a IR transformaria esse degrau num estalo (ou num ataque de reverb).
    Ramp curIn_;
    bool stale_ = false;  // ficou desligado: o estado está velho
};

}  // namespace resonare
