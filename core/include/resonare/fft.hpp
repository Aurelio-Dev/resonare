#pragma once

// FFT real de tamanho potência de 2, em float, sem dependências.
//
// Feita para a convolução particionada: os tamanhos são fixos e conhecidos na
// criação (as tabelas são montadas no construtor, no thread de controle);
// forward()/inverse() não alocam e podem rodar no thread de áudio.
//
// Espectro: n/2 + 1 bins complexos em dois vetores separados (re e im), que é
// o formato que vetoriza bem na multiplicação complexa.

#include <complex>
#include <cstddef>
#include <vector>

namespace resonare {

class RealFft {
public:
    // n: potência de 2, no mínimo 4.
    explicit RealFft(std::size_t n);

    std::size_t size() const { return n_; }
    std::size_t bins() const { return n_ / 2 + 1; }

    // in: n amostras. re/im: bins() valores cada.
    void forward(const float* in, float* re, float* im);
    // re/im: bins() valores (o vetor é usado como rascunho e não é alterado).
    // out: n amostras, já com a escala 1/n (forward + inverse = identidade).
    void inverse(const float* re, const float* im, float* out);

private:
    void complexFft(std::complex<float>* data, bool inverse) const;

    std::size_t n_, half_;
    std::vector<std::size_t> bitrev_;
    std::vector<std::complex<float>> twiddle_;  // da FFT complexa de n/2 pontos
    std::vector<std::complex<float>> split_;    // e^{-2 pi i k / n}, k < n/2
    std::vector<std::complex<float>> work_;
};

}  // namespace resonare
