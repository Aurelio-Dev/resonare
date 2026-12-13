#pragma once

// Leitura de arquivos SOFA (AES69, o formato padrão de HRTF) para o surround
// virtual. Usa a libmysofa (third_party/libmysofa, BSD) e precisa da zlib, por
// isso fica numa biblioteca à parte (resonare_sofa), fora do núcleo.

#include <cstddef>

#include "resonare/surround.hpp"

namespace resonare {
namespace sofa {

// Códigos de retorno de load() (iguais aos da JNI).
enum class Status : int {
    Ok = 0,
    InvalidFormat = 1,   // não é um SOFA (HDF5/netCDF-4) legível
    Unsupported = 2,     // SOFA válido, mas sem HRIR de 2 ouvidos utilizável
    NoMemory = 3,
    TooLarge = 4,        // direções demais
};

struct Info {
    std::size_t directions = 0;
    std::size_t length = 0;       // amostras por IR (depois de aplicar Data.Delay)
    double sampleRate = 0.0;
    double minDistance = 0.0, maxDistance = 0.0;  // m
    bool conventionsOk = false;   // passou na conferência de convenções da libmysofa
};

// Lê um arquivo SOFA da memória para um HrtfSet (ainda não "preparado": o
// motor chama surround::prepareHrtf). info pode ser nullptr.
Status load(const void* data, std::size_t size, HrtfSet& out, Info* info);

}  // namespace sofa
}  // namespace resonare
