cmake_minimum_required(VERSION 3.22)
project(haasjni LANGUAGES C CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

# Haas-ASR の haas-gguf（公式の C++ 実装）のソース。CI が決まったコミットを取得してここに置く
set(HAAS_GGUF_DIR ${CMAKE_CURRENT_SOURCE_DIR}/haas-asr/ondevice/gguf)
if(NOT EXISTS ${HAAS_GGUF_DIR}/src/main.cpp)
    message(FATAL_ERROR "haas-gguf sources not found in ${HAAS_GGUF_DIR}; see .github/workflows/build.yml")
endif()

# ggml は haas-gguf と同じ公式リリース v1.2.0 を、アーカイブの SHA-256 で固定して使う
if(POLICY CMP0135)
    cmake_policy(SET CMP0135 NEW)
endif()
include(FetchContent)
FetchContent_Declare(
    ggml
    URL https://github.com/ggml-org/ggml/archive/refs/tags/v1.2.0.tar.gz
    URL_HASH SHA256=ed0e3f032e719572b14b420f4c01b16ac3cc38e8164c2ed4e0f7ea126102db42
)
set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
set(GGML_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(GGML_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(GGML_NATIVE OFF CACHE BOOL "" FORCE)
# ggml 自身のスレッドプールを使う（libomp.so を同梱しなくて済む）
set(GGML_OPENMP OFF CACHE BOOL "" FORCE)
# Galaxy S26 世代の CPU（ARMv9）はどれも dotprod / i8mm / fp16 に対応している
set(GGML_CPU_ARM_ARCH "armv8.2-a+dotprod+i8mm+fp16" CACHE STRING "" FORCE)
FetchContent_MakeAvailable(ggml)

add_library(haasjni SHARED
    haas_jni.cpp
    ${HAAS_GGUF_DIR}/src/model.cpp
    ${HAAS_GGUF_DIR}/src/mel.cpp
    ${HAAS_GGUF_DIR}/src/encoder.cpp
    ${HAAS_GGUF_DIR}/src/decoder.cpp
    ${HAAS_GGUF_DIR}/src/boosting.cpp
    ${HAAS_GGUF_DIR}/src/live.cpp
    ${HAAS_GGUF_DIR}/src/tokenizer.cpp
    ${HAAS_GGUF_DIR}/src/wav.cpp
    ${HAAS_GGUF_DIR}/src/npy.cpp
)
target_include_directories(haasjni PRIVATE ${HAAS_GGUF_DIR}/src)
target_compile_options(haasjni PRIVATE -fexceptions -frtti -O3)
target_link_libraries(haasjni PRIVATE ggml log)
# 16 KB ページサイズの端末でも読み込めるようにする
target_link_options(haasjni PRIVATE "-Wl,-z,max-page-size=16384")
