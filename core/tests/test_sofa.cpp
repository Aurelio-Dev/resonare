// Testes do leitor de SOFA: o arquivo embutido no app (HRTF do KEMAR do MIT)
// e arquivos quebrados (não podem derrubar o app).
#include <cmath>
#include <cstdio>
#include <fstream>
#include <iterator>
#include <random>
#include <vector>

#include "resonare/engine.hpp"
#include "resonare/sofa.hpp"

namespace {

int failures = 0;

void check(bool ok, const char* what) {
    std::printf("%s %s\n", ok ? "[ok]  " : "[FALHA]", what);
    if (!ok) ++failures;
}

std::vector<char> readFile(const char* path) {
    std::ifstream f(path, std::ios::binary);
    return std::vector<char>((std::istreambuf_iterator<char>(f)), std::istreambuf_iterator<char>());
}

}  // namespace

int main() {
    const auto kemar = readFile(RESONARE_SOFA_DIR "/mit_kemar.sofa");
    check(kemar.size() > 100000, "SOFA embutido encontrado (assets/hrtf/mit_kemar.sofa)");

    resonare::HrtfSet set;
    resonare::sofa::Info info;
    const auto st = resonare::sofa::load(kemar.data(), kemar.size(), set, &info);
    std::printf("        KEMAR: %zu direções, %zu amostras, %.0f Hz, %.2f m\n", info.directions, info.length,
                info.sampleRate, info.minDistance);
    check(st == resonare::sofa::Status::Ok && info.directions == 710 && info.sampleRate == 44100.0 &&
              info.conventionsOk,
          "SOFA: lê a HRTF do KEMAR (710 direções, 44,1 kHz)");

    // Coordenadas: o SOFA usa azimute 90 = esquerda. Na direção (90, 0) o
    // ouvido esquerdo tem que receber mais energia que o direito.
    {
        std::size_t idx = 0;
        double best = 1e9;
        for (std::size_t i = 0; i < set.count(); ++i) {
            const double d = std::fabs(set.azimuth[i] - 90.0) + std::fabs(set.elevation[i]);
            if (d < best) {
                best = d;
                idx = i;
            }
        }
        double el = 0, er = 0;
        for (std::size_t k = 0; k < set.length; ++k) {
            el += double(set.left[idx * set.length + k]) * set.left[idx * set.length + k];
            er += double(set.right[idx * set.length + k]) * set.right[idx * set.length + k];
        }
        std::printf("        azimute 90: ouvido E/D %+.1f dB\n", 10 * std::log10(el / er));
        check(el > 4.0 * er, "SOFA: azimute 90 é a esquerda (ouvido esquerdo mais forte)");
    }

    // No motor: a HRTF do KEMAR com sala, tocando ruído estéreo.
    {
        resonare::Engine e(48000.0, 2);
        check(e.setSurroundHrtf(&set) == resonare::ImpulseStatus::Ok, "SOFA: motor aceita a HRTF do KEMAR");
        resonare::SurroundDesign d;
        d.source = resonare::SurroundSource::Hrtf;
        check(e.setSurroundDesign(d) == resonare::ImpulseStatus::Ok && e.surroundLength() > 0,
              "SOFA: monta a IR do surround com a HRTF do KEMAR");
        resonare::SurroundParams sp;
        sp.enabled = true;
        e.setSurround(sp);
        std::mt19937 rng(3);
        std::normal_distribution<float> g(0.0f, 0.1f);
        const std::size_t frames = 96000;
        std::vector<float> buf(frames * 2);
        for (auto& v : buf) v = g(rng);
        double in = 0, out = 0;
        for (std::size_t i = frames / 2; i < frames; ++i) in += double(buf[2 * i]) * buf[2 * i];
        for (std::size_t off = 0; off < frames; off += 960) e.process(buf.data() + off * 2, 960);
        for (std::size_t i = frames / 2; i < frames; ++i) out += double(buf[2 * i]) * buf[2 * i];
        const double db = 10 * std::log10(out / in);
        std::printf("        KEMAR com sala, ruído estéreo: volume %+.2f dB\n", db);
        check(std::isfinite(db) && std::fabs(db) < 3.0, "SOFA: surround com KEMAR mantém o volume");
    }

    // Arquivos quebrados: pedaços do KEMAR, lixo e vazio. Nada pode travar.
    {
        bool allFailed = true;
        for (std::size_t cut : {std::size_t(0), std::size_t(8), std::size_t(512), std::size_t(4096),
                                kemar.size() / 3, kemar.size() / 2, kemar.size() - 100}) {
            resonare::HrtfSet s;
            const auto r = resonare::sofa::load(kemar.data(), cut, s, nullptr);
            if (r == resonare::sofa::Status::Ok) allFailed = false;
        }
        std::mt19937 rng(5);
        std::vector<char> junk(200000);
        for (auto& c : junk) c = static_cast<char>(rng());
        resonare::HrtfSet s;
        const auto r = resonare::sofa::load(junk.data(), junk.size(), s, nullptr);
        check(allFailed && r != resonare::sofa::Status::Ok, "SOFA: arquivo cortado ou lixo é recusado sem travar");
        // Um WAV (ou qualquer coisa que não seja HDF5) também.
        const char wav[] = "RIFF\x24\x00\x00\x00WAVEfmt ";
        check(resonare::sofa::load(wav, sizeof(wav), s, nullptr) == resonare::sofa::Status::InvalidFormat,
              "SOFA: recusa arquivo que não é SOFA");
    }

    std::printf("%s\n", failures == 0 ? "Todos os testes passaram." : "Há testes falhando.");
    return failures == 0 ? 0 : 1;
}
