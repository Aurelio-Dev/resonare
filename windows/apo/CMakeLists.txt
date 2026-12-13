# DLL que será registrada como APO (Audio Processing Object) do Windows.
# Por enquanto só expõe o núcleo; a classe COM do APO entra numa próxima etapa.
add_library(resonare_apo SHARED
  src/dllmain.cpp
  src/resonare_apo.def
)
target_link_libraries(resonare_apo PRIVATE resonare::core)
target_compile_definitions(resonare_apo PRIVATE UNICODE _UNICODE WIN32_LEAN_AND_MEAN)
