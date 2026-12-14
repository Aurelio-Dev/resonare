cmake_minimum_required(VERSION 3.22)
project(resonare_core VERSION 0.15.0 LANGUAGES CXX)

# Núcleo DSP compartilhado entre Android (via JNI) e Windows (via APO).
# Sem dependências externas de propósito: precisa compilar no NDK e no MSVC.

option(RESONARE_BUILD_TESTS "Compila os testes do núcleo" ${PROJECT_IS_TOP_LEVEL})

add_library(resonare_core STATIC
  src/bass.cpp
  src/clarity.cpp
  src/dialogue.cpp
  src/game_mode.cpp
  src/dynamic_eq.cpp
  src/fet_compressor.cpp
  src/reverb.cpp
  src/spectrum_extension.cpp
  src/tube.cpp
  src/tape.cpp
  src/eq_saturation.cpp
  src/psycho_bass.cpp
  src/stereo_image.cpp
  src/spatial_eq.cpp
  src/speaker.cpp
  src/spectrum.cpp
  src/surround.cpp
  src/biquad.cpp
  src/compressor.cpp
  src/convolver.cpp
  src/fft.cpp
  src/crossfeed.cpp
  src/leveler.cpp
  src/limiter.cpp
  src/engine.cpp
  src/resonare_c.cpp
)
add_library(resonare::core ALIAS resonare_core)

target_include_directories(resonare_core PUBLIC
  $<BUILD_INTERFACE:${CMAKE_CURRENT_SOURCE_DIR}/include>
)
target_compile_features(resonare_core PUBLIC cxx_std_17)
set_target_properties(resonare_core PROPERTIES POSITION_INDEPENDENT_CODE ON)

if(MSVC)
  target_compile_options(resonare_core PRIVATE /W4 /permissive-)
else()
  target_compile_options(resonare_core PRIVATE -Wall -Wextra -Wpedantic)
endif()

# Leitor de SOFA (HRTF do surround virtual): libmysofa + zlib. Opcional,
# porque o MSVC não tem zlib; o Android liga sempre.
set(_resonare_sofa_default OFF)
if(ANDROID)
  set(_resonare_sofa_default ON)
else()
  find_package(ZLIB QUIET)
  if(ZLIB_FOUND)
    set(_resonare_sofa_default ON)
  endif()
endif()
option(RESONARE_WITH_SOFA "Compila o leitor de arquivos SOFA (precisa da zlib)" ${_resonare_sofa_default})
if(RESONARE_WITH_SOFA)
  add_subdirectory(${CMAKE_CURRENT_SOURCE_DIR}/../third_party/libmysofa ${CMAKE_CURRENT_BINARY_DIR}/libmysofa)
  add_library(resonare_sofa STATIC sofa/src/sofa.cpp)
  add_library(resonare::sofa ALIAS resonare_sofa)
  target_include_directories(resonare_sofa PUBLIC $<BUILD_INTERFACE:${CMAKE_CURRENT_SOURCE_DIR}/sofa/include>)
  target_link_libraries(resonare_sofa PUBLIC resonare::core PRIVATE mysofa_min)
  set_target_properties(resonare_sofa PROPERTIES POSITION_INDEPENDENT_CODE ON)
endif()

if(RESONARE_BUILD_TESTS)
  enable_testing()
  add_executable(resonare_core_tests tests/test_engine.cpp)
  find_package(Threads REQUIRED)
  target_link_libraries(resonare_core_tests PRIVATE resonare::core Threads::Threads)
  # Os testes criam muitos Engine (~100 KB cada) na pilha do main; o MSVC não
  # reaproveita o espaço entre os blocos e estourava a pilha padrão de 1 MB.
  if(MSVC)
    target_link_options(resonare_core_tests PRIVATE /STACK:16777216)
  endif()
  add_test(NAME resonare_core_tests COMMAND resonare_core_tests)
  if(RESONARE_WITH_SOFA)
    # Lê o SOFA embutido no app (HRTF do KEMAR do MIT) e arquivos quebrados.
    add_executable(resonare_sofa_tests tests/test_sofa.cpp)
    target_link_libraries(resonare_sofa_tests PRIVATE resonare::sofa)
    target_compile_definitions(resonare_sofa_tests PRIVATE
      RESONARE_SOFA_DIR="${CMAKE_CURRENT_SOURCE_DIR}/../android/app/src/main/assets/hrtf")
    add_test(NAME resonare_sofa_tests COMMAND resonare_sofa_tests)
  endif()
endif()
