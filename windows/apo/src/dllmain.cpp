// Ponto de entrada da DLL do APO.
//
// Próximos passos (provisório, veja docs/ARCHITECTURE.md):
//  - Implementar uma classe derivada de CBaseAudioProcessingObject
//    (IAudioProcessingObjectRT::APOProcess chama resonare_process).
//  - DllGetClassObject / DllRegisterServer para o registro COM.
//  - Instalador que associa o APO aos dispositivos de saída (SFX/MFX).
#include <windows.h>

#include "resonare/resonare.h"

BOOL APIENTRY DllMain(HMODULE module, DWORD reason, LPVOID) {
    if (reason == DLL_PROCESS_ATTACH) {
        DisableThreadLibraryCalls(module);
    }
    return TRUE;
}

// Exportação de diagnóstico: permite conferir que a DLL carrega o núcleo.
extern "C" const char* ResonareApoVersion() { return resonare_version(); }
