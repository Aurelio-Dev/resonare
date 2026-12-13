#pragma once

// Surround virtual para fone (virtualização de caixas de som).
//
// No fone, o estéreo fica "dentro da cabeça": cada ouvido escuta só o seu
// canal, sem a sala e sem o filtro que a cabeça e a orelha fazem no som que
// vem de fora. O surround virtual põe duas caixas de som virtuais na frente
// do ouvinte (a ±ângulo) e calcula como o som de cada uma chega em cada
// ouvido: HRTF (cabeça + orelha) do som direto, reflexões de uma sala
// retangular (fontes-imagem até a 3ª ordem, cada uma com a HRTF da direção
// de onde chega) e uma cauda de reverberação difusa. O resultado é uma
// resposta ao impulso de 4 caminhos (caixa E -> ouvido E, E -> D, D -> E,
// D -> D), que toca no mesmo motor de convolução do convolver (sem latência).
//
// Duas fontes de HRTF:
//  - modelo de cabeça (sem arquivo): esfera com atraso entre os ouvidos e
//    sombra da cabeça (modelo de Brown e Duda, 1998). É o modo simples,
//    "Headphone Surround", leve e sem coloração forte;
//  - HRTF medida (arquivo SOFA / AES69, ex.: a do boneco KEMAR do MIT, que
//    vem embutida no app, ou a de um arquivo do usuário).
//
// O timbre é corrigido: um EQ de fase mínima deixa plana a soma de energia do
// som direto das duas caixas (o que você ouve de um estéreo comum), para o
// efeito abrir o palco sem deixar o som "abafado" ou "metálico".
//
// Tudo aqui roda no thread de controle (aloca e leva alguns ms); o áudio só
// vê a IR pronta, pela troca com crossfade do ConvolverStage.

#include <cstddef>
#include <vector>

#include "resonare/convolver.hpp"

namespace resonare {

// Um conjunto de HRIRs (respostas ao impulso da cabeça) medidas em várias
// direções. Coordenadas como no SOFA: azimute em graus, 0 = frente,
// 90 = esquerda; elevação em graus, 90 = em cima; distância em metros.
struct HrtfSet {
    double sampleRate = 0.0;
    std::size_t length = 0;  // amostras por IR
    std::vector<float> azimuth, elevation, distance;
    std::vector<float> left, right;  // [direção * length + amostra]

    std::size_t count() const { return azimuth.size(); }
};

enum class SurroundSource : int {
    HeadModel = 0,  // modelo de cabeça, sem arquivo
    Hrtf = 1,       // a HRTF entregue por setHrtf (SOFA)
};

// Geometria das caixas virtuais e da sala. Mudar isto reconstrói a IR.
struct SurroundDesign {
    SurroundSource source = SurroundSource::HeadModel;
    double angleDeg = 30.0;  // meia-abertura das caixas: 10 a 90 graus (30 = estéreo padrão)
    double distanceM = 2.0;  // distância das caixas: 0,5 a 5 m
    double roomSize = 0.4;   // 0 (sala pequena e seca) a 1 (sala grande)
    double reverb = 0.35;    // quantidade de sala (reflexões e cauda): 0 a 1

    bool operator==(const SurroundDesign& o) const {
        return source == o.source && angleDeg == o.angleDeg && distanceM == o.distanceM &&
               roomSize == o.roomSize && reverb == o.reverb;
    }
    bool operator!=(const SurroundDesign& o) const { return !(*this == o); }
};

// Parâmetros de tempo real (mudam sem reconstruir a IR).
struct SurroundParams {
    bool enabled = false;
    double mix = 1.0;     // 0 = só o original, 1 = só o virtualizado
    double gainDb = 0.0;  // -12 a +12 dB no som virtualizado
};

namespace surround {

// Limites de segurança para HRTFs de arquivo.
constexpr std::size_t kMaxHrirLength = 1024;  // amostras (na taxa do arquivo)
constexpr std::size_t kMaxDirections = 20000;

// Arruma uma HRTF recém-lida: confere tamanhos, troca NaN por 0, corta o
// atraso comum do começo (o som chega antes, sem mudar a diferença entre os
// ouvidos) e limita o tamanho. Devolve false se não der para usar.
bool prepareHrtf(HrtfSet& set);

// HRIR do modelo de cabeça para uma direção, na taxa sampleRate.
void headModelHrir(double azimuthDeg, double elevationDeg, double sampleRate, std::vector<float>& left,
                   std::vector<float>& right);

// Monta a IR de 4 caminhos (intercalada: E->E, E->D, D->E, D->D) na taxa
// sampleRate. hrtf só é usado com SurroundSource::Hrtf (e precisa existir).
// makeupGain (opcional) recebe o ganho para usar depois da normalização de
// energia do convolver: um som mono soma as duas caixas e sairia mais alto
// que um estéreo "aberto"; o ganho deixa os dois casos a ~1,5 dB do original.
ImpulseStatus buildImpulse(const SurroundDesign& design, const HrtfSet* hrtf, double sampleRate,
                           std::vector<float>& interleaved, std::size_t& frames, double* makeupGain = nullptr);

}  // namespace surround

}  // namespace resonare
