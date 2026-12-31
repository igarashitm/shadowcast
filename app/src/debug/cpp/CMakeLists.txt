# libcat_llama.so: llama.cpp's CPU backend behind the three functions of CatLlama.kt, and nothing
# else exported, so the linker drops what they don't reach. Built by buildLlamaCpp in
# app/build.gradle.kts, for debug builds only (#93). LLAMA_SOURCE is llama.cpp's unpacked release.
cmake_minimum_required(VERSION 3.22)
project(cat_llama C CXX)
set(CMAKE_CXX_STANDARD 17)

set(BUILD_SHARED_LIBS OFF)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)
foreach(part COMMON TESTS TOOLS EXAMPLES SERVER APP)
    set(LLAMA_BUILD_${part} OFF)
endforeach()
set(LLAMA_OPENSSL OFF)
set(GGML_NATIVE OFF)
set(GGML_OPENMP OFF)
set(GGML_LLAMAFILE OFF)
if(ANDROID_ABI STREQUAL "arm64-v8a")
    # Integer dot products are several times faster; cat_llama.cpp checks that the CPU has them.
    set(GGML_CPU_ARM_ARCH armv8.2-a+dotprod+fp16)
endif()
add_compile_options(-ffunction-sections -fdata-sections -fvisibility=hidden)
add_subdirectory(${LLAMA_SOURCE} llama EXCLUDE_FROM_ALL)

add_library(cat_llama SHARED cat_llama.cpp)
target_link_libraries(cat_llama PRIVATE llama log)
target_link_options(cat_llama PRIVATE
    -Wl,--gc-sections -Wl,--exclude-libs,ALL -Wl,-z,max-page-size=16384 -s)
