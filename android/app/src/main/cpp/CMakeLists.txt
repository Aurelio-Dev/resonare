cmake_minimum_required(VERSION 3.22.1)
project(resonare_android LANGUAGES CXX)

# Reaproveita o núcleo DSP compartilhado em ../../../../../core
add_subdirectory(${CMAKE_CURRENT_SOURCE_DIR}/../../../../../core ${CMAKE_CURRENT_BINARY_DIR}/core)

add_library(resonare_jni SHARED resonare_jni.cpp capture_processor.cpp)
target_link_libraries(resonare_jni PRIVATE resonare::core resonare::sofa log)

# O APK de teste é "debug", mas o áudio precisa do núcleo otimizado: sem -O2 o
# convolver com IR longa não dá conta do tempo real.
target_compile_options(resonare_core PRIVATE -O2)
target_compile_options(resonare_jni PRIVATE -O2)
# O surround monta a IR (HRTF, sala) a cada ajuste: otimizado também.
target_compile_options(resonare_sofa PRIVATE -O2)
target_compile_options(mysofa_min PRIVATE -O2)
