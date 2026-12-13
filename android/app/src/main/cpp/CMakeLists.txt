cmake_minimum_required(VERSION 3.22.1)
project(resonare_android LANGUAGES CXX)

# Reaproveita o núcleo DSP compartilhado em ../../../../../core
add_subdirectory(${CMAKE_CURRENT_SOURCE_DIR}/../../../../../core ${CMAKE_CURRENT_BINARY_DIR}/core)

add_library(resonare_jni SHARED resonare_jni.cpp capture_processor.cpp)
target_link_libraries(resonare_jni PRIVATE resonare::core log)
