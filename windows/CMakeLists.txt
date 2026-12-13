cmake_minimum_required(VERSION 3.22)
project(resonare_windows VERSION 0.1.0 LANGUAGES CXX)

if(NOT WIN32)
  message(FATAL_ERROR "O lado Windows só compila no Windows (MSVC).")
endif()

add_subdirectory(../core ${CMAKE_CURRENT_BINARY_DIR}/core)
add_subdirectory(apo)
