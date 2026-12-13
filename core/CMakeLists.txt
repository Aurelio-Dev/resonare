cmake_minimum_required(VERSION 3.22)
project(resonare_core VERSION 0.7.0 LANGUAGES CXX)

# Núcleo DSP compartilhado entre Android (via JNI) e Windows (via APO).
# Sem dependências externas de propósito: precisa compilar no NDK e no MSVC.

option(RESONARE_BUILD_TESTS "Compila os testes do núcleo" ${PROJECT_IS_TOP_LEVEL})

add_library(resonare_core STATIC
  src/bass.cpp
  src/clarity.cpp
  src/speaker.cpp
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
endif()
