#pragma once

#include <array>
#include <atomic>
#include <cstddef>
#include <memory>
#include <mutex>
#include <vector>

#include "resonare/bass.hpp"
#include "resonare/biquad.hpp"
#include "resonare/clarity.hpp"
#include "resonare/compressor.hpp"
#include "resonare/convolver.hpp"
#include "resonare/crossfeed.hpp"
#include "resonare/dialogue.hpp"
#include "resonare/dynamic_eq.hpp"
#include "resonare/eq_saturation.hpp"
#include "resonare/fet_compressor.hpp"
#include "resonare/game_mode.hpp"
#include "resonare/leveler.hpp"
#include "resonare/limiter.hpp"
#include "resonare/psycho_bass.hpp"
#include "resonare/ramp.hpp"
#include "resonare/reverb.hpp"
#include "resonare/spatial_eq.hpp"
#include "resonare/speaker.hpp"
#include "resonare/spectrum_extension.hpp"
#include "resonare/stereo_image.hpp"
#include "resonare/surround.hpp"
#include "resonare/tape.hpp"
#include "resonare/triple_buffer.hpp"
#include "resonare/tube.hpp"

namespace resonare {

// 72: EQ gráfico de 31 bandas + até 16 filtros da correção do fone (AutoEQ)
// + perfil auditivo (9 filtros por ouvido) = 65, com folga.
constexpr std::size_t kMaxBands = 72;
constexpr std::size_t kMaxChannels = 8;

// Volume de saída e balanço esquerda/direita.
struct OutputParams {
    double gainDb = 0.0;   // -30 a +12 dB
    double balance = 0.0;  // -1 (só esquerda) a +1 (só direita); 0 = centro
};

// Todos os parâmetros do motor. Os efeitos da v1 entram aqui como novos campos.
struct EngineParams {
    bool enabled = true;
    double preampDb = 0.0;
    // Tempo da transição suave ao mudar um parâmetro. 0 = troca instantânea.
    double smoothingMs = 20.0;
    std::size_t bandCount = 0;
    std::array<BiquadParams, kMaxBands> bands{};
    EqSaturationParams eqSaturation{};
    DynamicEqParams dynamicEq{};
    BassParams bass{};
    PsychoBassParams psychoBass{};
    ClarityParams clarity{};
    SpectrumExtensionParams spectrumExtension{};
    TubeParams tube{};
    TapeParams tape{};
    DialogueParams dialogue{};
    GameModeParams gameMode{};
    StereoImageParams stereoImage{};
    SpatialEqParams spatialEq{};
    ConvolverParams convolver{};
    SurroundParams surround{};
    ReverbParams reverb{};
    CrossfeedParams crossfeed{};
    LevelerParams leveler{};
    FetCompressorParams fetCompressor{};
    CompressorParams compressor{};
    SpeakerParams speaker{};
    OutputParams output{};
    LimiterParams limiter{};
};

// Motor de áudio. Cadeia: pré-amplificação -> EQ paramétrico -> saturação
// por banda do EQ -> EQ dinâmico
// -> reforço de graves -> grave psicoacústico -> clarity -> extensão de
// espectro -> simulador de válvula -> gravador de fita -> realce de diálogo
// -> modo jogo -> imagem estéreo -> EQ espacial ->
// convolver -> surround virtual -> reverberação -> crossfeed -> nivelador de
// volume -> compressor FET -> compressor multibanda -> otimização de
// alto-falante -> volume e balanço ->
// (mistura liga/desliga) -> limitador final.
//
// Latência fixa de latencyFrames() (1,5 ms, a antecipação do limitador), que
// existe sempre, com o limitador ligado ou não. O convolver não soma latência.
//
// Threads:
//  - set*() podem ser chamados de qualquer thread de controle (ex.: interface),
//    inclusive enquanto process() roda. Não alocam memória. Entre si usam um
//    mutex, que o thread de áudio nunca toca.
//  - process() e reset() só no thread de áudio. Não alocam, não travam e não
//    esperam pelo thread de controle: os parâmetros chegam por um buffer triplo
//    sem lock e são lidos no início de cada bloco.
//
// Troca sem estalos:
//  - ganho, frequência e Q de uma banda andam até o valor novo em
//    smoothingMs (coeficientes recalculados a cada kControlBlock amostras);
//  - pré-amplificação e liga/desliga são rampas por amostra;
//  - mudanças de estrutura (tipo de filtro, número de bandas) fazem um
//    crossfade entre a cadeia antiga e a nova.
class Engine {
public:
    static constexpr std::size_t kMaxBands = resonare::kMaxBands;
    static constexpr std::size_t kMaxChannels = resonare::kMaxChannels;
    // Amostras entre recálculos de coeficientes durante uma transição.
    static constexpr std::size_t kControlBlock = 32;

    Engine(double sampleRate, std::size_t channels);
    Engine(const Engine&) = delete;
    Engine& operator=(const Engine&) = delete;

    // --- Thread de controle ---
    void setParams(const EngineParams& params);
    EngineParams params() const;
    void setPreampDb(double db);
    // No máximo kMaxBands; o excesso é ignorado.
    void setBands(const BiquadParams* bands, std::size_t count);
    void setBands(const std::vector<BiquadParams>& bands) { setBands(bands.data(), bands.size()); }
    void setEnabled(bool enabled);
    void setSmoothingMs(double ms);
    void setBass(const BassParams& bass);
    void setPsychoBass(const PsychoBassParams& psychoBass);
    void setDynamicEq(const DynamicEqParams& dynamicEq);
    void setClarity(const ClarityParams& clarity);
    void setSpectrumExtension(const SpectrumExtensionParams& spectrumExtension);
    void setTube(const TubeParams& tube);
    void setTape(const TapeParams& tape);
    void setEqSaturation(const EqSaturationParams& eqSaturation);
    void setReverb(const ReverbParams& reverb);
    void setFetCompressor(const FetCompressorParams& fetCompressor);
    void setDialogue(const DialogueParams& dialogue);
    void setGameMode(const GameModeParams& gameMode);
    void setStereoImage(const StereoImageParams& stereoImage);
    void setSpatialEq(const SpatialEqParams& spatialEq);
    // Sala virtual do "longe" do EQ espacial. Monta a IR aqui (aloca; alguns
    // ms) e o áudio troca com crossfade: chamar de um thread de fundo, como
    // setSurroundDesign. Sem chamar, o "longe" só abaixa o som direto.
    ImpulseStatus setSpatialRoom(SpatialRoom room);
    // Duração da IR da sala do EQ espacial, em amostras (0 = nenhuma).
    std::size_t spatialRoomLength() const { return spatialEq_.roomLength(); }
    void setSpeaker(const SpeakerParams& speaker);
    void setOutput(const OutputParams& output);
    void setCrossfeed(const CrossfeedParams& crossfeed);
    void setLeveler(const LevelerParams& leveler);
    void setCompressor(const CompressorParams& compressor);
    void setLimiter(const LimiterParams& limiter);
    void setConvolver(const ConvolverParams& convolver);
    // Troca a resposta ao impulso do convolver (frames = 0 tira). Prepara tudo
    // aqui (aloca; pode levar alguns ms com IR longa) e o áudio troca com
    // crossfade. Pode rodar junto com os outros set* (não usa o mutex deles).
    ImpulseStatus setConvolverImpulse(const float* interleaved, std::size_t frames, std::size_t irChannels,
                                      double irSampleRate);
    // Duração da IR atual em amostras (na taxa do motor). 0 = nenhuma.
    std::size_t convolverLength() const { return convolver_.impulseLength(); }
    // Surround virtual: liga/desliga, mistura e ganho (tempo real, como os outros set*).
    void setSurround(const SurroundParams& surround);
    // Geometria (caixas virtuais e sala) e fonte da HRTF. Monta a IR de 4
    // caminhos aqui (aloca; alguns ms) e o áudio troca com crossfade. Como
    // setConvolverImpulse, não usa o mutex dos outros set*: chamar de um
    // thread de fundo. Repetir a mesma geometria não refaz nada.
    // Devolve NoHrtf se a fonte for Hrtf e nenhuma tiver sido carregada (o
    // surround passa o som como está até chegar uma).
    ImpulseStatus setSurroundDesign(const SurroundDesign& design);
    // Troca a HRTF medida (SOFA). nullptr tira. Se a geometria atual usa a
    // HRTF, a IR é refeita. Mesmas regras de thread de setSurroundDesign.
    ImpulseStatus setSurroundHrtf(const HrtfSet* hrtf);
    // Duração da IR atual do surround, em amostras (0 = nenhuma).
    std::size_t surroundLength() const { return surround_.impulseLength(); }
    // Redução de ganho do limitador no último bloco, em dB (0 = sem redução,
    // negativo = limitando). Pode ser lido de qualquer thread (para medidores).
    float limiterGainReductionDb() const { return gainReductionDb_.load(std::memory_order_relaxed); }
    // Ganho atual do nivelador, em dB (positivo = subindo o volume).
    float levelerGainDb() const { return levelerGainDb_.load(std::memory_order_relaxed); }
    // Volume medido pelo nivelador na entrada dele, em LUFS (-70 = silêncio ou desligado).
    float levelerLoudnessLufs() const { return levelerLoudness_.load(std::memory_order_relaxed); }
    // Realce de diálogo agindo agora: 0 a 1 (voz detectada).
    float dialogueActivity() const { return dialogueActivity_.load(std::memory_order_relaxed); }
    // Modo jogo, em dB: reforço dos passos (>= 0), redução dos graves (<= 0),
    // reforço dos sons baixos (>= 0).
    float gameFootstepDb() const { return gameFootstepDb_.load(std::memory_order_relaxed); }
    float gameBoomDb() const { return gameBoomDb_.load(std::memory_order_relaxed); }
    float gameQuietDb() const { return gameQuietDb_.load(std::memory_order_relaxed); }
    // Quanto a proteção do alto-falante está abaixando os graves, em dB (<= 0).
    float speakerProtectionDb() const { return speakerProtectionDb_.load(std::memory_order_relaxed); }
    // Maior redução de ganho de uma banda do compressor no último bloco, em dB (<= 0).
    float compressorReductionDb(std::size_t band) const {
        return band < MultibandCompressor::kBands ? compressorReductionDb_[band].load(std::memory_order_relaxed)
                                                  : 0.0f;
    }

    // Simulador de válvula: pico de entrada recente (linear, 0 = desligado).
    float tubeInputPeak() const { return tubeInputPeak_.load(std::memory_order_relaxed); }
    // Gravador de fita: pico de entrada recente (linear, 0 = desligado).
    float tapeInputPeak() const { return tapeInputPeak_.load(std::memory_order_relaxed); }
    // Saturação por banda do EQ: pico dos harmônicos criados por uma banda no
    // último bloco (dBFS; -100 = nada ou desligado).
    float eqSaturationDb(std::size_t band) const {
        return band < EqSaturation::kMaxBands ? eqSaturationDb_[band].load(std::memory_order_relaxed) : -100.0f;
    }
    // Extensão de espectro: corte detectado na música (Hz; 0 = sem corte ou
    // ainda medindo) e onde os agudos recriados começam agora (Hz).
    float spectrumCutoffHz() const { return spectrumCutoffHz_.load(std::memory_order_relaxed); }
    float spectrumStartHz() const { return spectrumStartHz_.load(std::memory_order_relaxed); }
    // Compressor FET: maior redução no último bloco (dB, <= 0) e picos de
    // entrada e saída (dBFS; -100 = silêncio ou desligado).
    float fetReductionDb() const { return fetReductionDb_.load(std::memory_order_relaxed); }
    float fetInputDb() const { return fetInputDb_.load(std::memory_order_relaxed); }
    float fetOutputDb() const { return fetOutputDb_.load(std::memory_order_relaxed); }

    // Ganho atual de uma banda do EQ dinâmico, em dB (0 = parada).
    float dynamicEqGainDb(std::size_t band) const {
        return band < DynamicEq::kMaxBands ? dynamicEqGainDb_[band].load(std::memory_order_relaxed) : 0.0f;
    }
    // Correlação entre os canais na saída (últimos ~300 ms): +1 = mono,
    // 0 = canais sem relação (bem aberto), negativo = fase invertida (some no
    // mono). Em silêncio ou com outro número de canais que não 2: 1.
    float stereoCorrelation() const { return correlation_.load(std::memory_order_relaxed); }

    // --- Thread de áudio ---
    // Processa áudio float intercalado (L R L R ...) no próprio buffer.
    void process(float* interleaved, std::size_t frames);
    // Zera o estado dos filtros e pula direto para os parâmetros atuais.
    void reset();

    double sampleRate() const { return sampleRate_; }
    std::size_t latencyFrames() const { return limiter_.latencyFrames(); }
    std::size_t channels() const { return channels_; }

private:
    // Uma cadeia de bandas: parâmetros (com transição), coeficientes e estado.
    struct Bank {
        std::size_t count = 0;
        std::array<BiquadParams, kMaxBands> from{}, to{}, current{};
        std::array<bool, kMaxBands> moving{};
        std::array<BiquadCoeffs, kMaxBands> coeffs{};
        // Passo por amostra dos coeficientes, para andar suave dentro do bloco
        // de controle (sem "degraus" a cada kControlBlock amostras).
        std::array<BiquadCoeffs, kMaxBands> coeffStep{}, coeffEnd{};
        std::array<bool, kMaxBands> stepBand{};
        bool stepping = false;
        std::array<std::array<BiquadState, kMaxBands>, kMaxChannels> state{};
        std::size_t rampPos = 0, rampLen = 0;  // em amostras

        bool ramping() const { return rampPos < rampLen; }
        void resetState();
    };

    void publishLocked();
    void publishMeters(bool bypassed);
    void setOutputTarget(std::size_t rampSamples);
    void applyTarget();
    bool isStructuralChange(const Bank& bank) const;
    void setBankInstant(Bank& bank, const EngineParams& p);
    void advanceBankRamp(Bank& bank, std::size_t samples);
    static void stepCoeffs(Bank& bank);
    std::size_t smoothingSamples() const;

    double sampleRate_;
    std::size_t channels_;

    // Lado do controle.
    mutable std::mutex controlMutex_;
    EngineParams control_;
    TripleBuffer<EngineParams> exchange_;

    // Lado do áudio.
    EngineParams target_;
    bool primed_ = false;  // já processou algum bloco? (antes disso, troca instantânea)
    Ramp preamp_;          // ganho linear
    Ramp wet_;             // 0 = desligado (som original), 1 = ligado
    Ramp crossfade_;       // peso da cadeia nova durante a troca de estrutura
    bool crossfading_ = false;
    bool pendingStructural_ = false;
    std::array<Bank, 2> banks_{};
    std::size_t active_ = 0;
    DynamicEq dynamicEq_;
    BassBoost bass_;
    PsychoBass psychoBass_;
    Clarity clarity_;
    SpectrumExtension spectrumExtension_;
    TubeSimulator tube_;
    TapeMachine tape_;
    EqSaturation eqSaturation_;
    DialogueEnhancer dialogue_;
    GameMode gameMode_;
    StereoImage stereoImage_;
    SpatialEq spatialEq_;
    std::mutex spatialRoomMutex_;
    bool spatialRoomSet_ = false;
    SpatialRoom spatialRoom_ = SpatialRoom::Medium;
    ConvolverStage convolver_;
    // Surround virtual: o mesmo motor de convolução, com a IR montada por
    // surround::buildImpulse. O lado de controle (HRTF, geometria) tem mutex
    // próprio, que o áudio nunca toca.
    ConvolverStage surround_;
    ImpulseStatus rebuildSurroundLocked();
    std::mutex surroundMutex_;
    std::unique_ptr<HrtfSet> hrtf_;
    SurroundDesign design_{};
    bool designSet_ = false;
    bool designBuilt_ = false;
    SpeakerOptimizer speaker_;
    // Ganho de saída de cada canal (volume x balanço), linear.
    std::array<Ramp, kMaxChannels> outGain_{};
    Crossfeed crossfeed_;
    Reverb reverb_;
    Leveler leveler_;
    FetCompressor fet_;
    MultibandCompressor compressor_;
    Limiter limiter_;
    std::atomic<float> gainReductionDb_{0.0f};
    std::atomic<float> levelerGainDb_{0.0f};
    std::atomic<float> levelerLoudness_{-70.0f};
    std::atomic<float> dialogueActivity_{0.0f};
    std::atomic<float> gameFootstepDb_{0.0f};
    std::atomic<float> gameBoomDb_{0.0f};
    std::atomic<float> gameQuietDb_{0.0f};
    std::atomic<float> speakerProtectionDb_{0.0f};
    std::atomic<float> tubeInputPeak_{0.0f};
    std::atomic<float> tapeInputPeak_{0.0f};
    std::array<std::atomic<float>, EqSaturation::kMaxBands> eqSaturationDb_{};
    std::atomic<float> spectrumCutoffHz_{0.0f};
    std::atomic<float> spectrumStartHz_{0.0f};
    std::atomic<float> fetReductionDb_{0.0f};
    std::atomic<float> fetInputDb_{-100.0f};
    std::atomic<float> fetOutputDb_{-100.0f};
    std::array<std::atomic<float>, MultibandCompressor::kBands> compressorReductionDb_{};
    std::array<std::atomic<float>, DynamicEq::kMaxBands> dynamicEqGainDb_{};
    // Medidor de correlação: médias (um polo, ~300 ms) de E*D, E² e D².
    double corrLR_ = 0.0, corrLL_ = 0.0, corrRR_ = 0.0, corrCoeff_ = 0.0;
    void measureCorrelation(const float* interleaved, std::size_t frames);
    std::atomic<float> correlation_{1.0f};
};

}  // namespace resonare
