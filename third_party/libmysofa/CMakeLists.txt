# libmysofa (leitor de arquivos SOFA / AES69), só a parte de leitura.
# Original: https://github.com/hoene/libmysofa (BSD 3 cláusulas, ver LICENSE).
# Versão 1.3.5, commit 648eed03472e6720a1ea45d1a1f86c4efb569ff9.
# Precisa da zlib (o HDF5 dos arquivos SOFA costuma vir comprimido).
cmake_minimum_required(VERSION 3.22)
project(mysofa_min LANGUAGES C)

add_library(mysofa_min STATIC
  src/hdf/btree.c
  src/hdf/dataobject.c
  src/hdf/fractalhead.c
  src/hdf/gcol.c
  src/hdf/gunzip.c
  src/hdf/superblock.c
  src/hrtf/check.c
  src/hrtf/reader.c
  src/hrtf/spherical.c
  src/hrtf/tools.c
)
set_target_properties(mysofa_min PROPERTIES C_STANDARD 99 POSITION_INDEPENDENT_CODE ON)
target_include_directories(mysofa_min PUBLIC ${CMAKE_CURRENT_SOURCE_DIR}/src/hrtf)
if(ANDROID)
  target_link_libraries(mysofa_min PUBLIC z m)
else()
  find_package(ZLIB REQUIRED)
  target_link_libraries(mysofa_min PUBLIC ZLIB::ZLIB)
  if(NOT WIN32)
    target_link_libraries(mysofa_min PUBLIC m)
  endif()
endif()
