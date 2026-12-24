cmake_minimum_required(VERSION 3.22.1)

project("l2c_fcr_hook")
set(CMAKE_CXX_STANDARD 23)

add_library(hiddenapi SHARED
        hiddenapi.cpp
)

target_compile_options(hiddenapi PRIVATE
        -O2
        -fvisibility=hidden
)

target_link_options(hiddenapi PRIVATE
        -Wl,--strip-all
        -Wl,--gc-sections
)

target_link_libraries(hiddenapi
        android
        log
)


set(XPOSED_SRC_DIR ${CMAKE_CURRENT_SOURCE_DIR}/../../xposed/cpp)

add_library(fluoride_hooks SHARED
        fluoride_hooks.cpp

        xz/xz_crc32.c
        xz/xz_crc64.c
        xz/xz_sha256.c
        xz/xz_dec_stream.c
        xz/xz_dec_lzma2.c
        xz/xz_dec_bcj.c
)

target_include_directories(fluoride_hooks PRIVATE
        xz
)

target_compile_definitions(fluoride_hooks PRIVATE
        XZ_DEC_X86
        XZ_DEC_ARM
        XZ_DEC_ARMTHUMB
        XZ_DEC_ARM64
        XZ_DEC_ANY_CHECK
        XZ_USE_CRC64
        XZ_USE_SHA256
        XZ_DEC_CONCATENATED
)

target_link_libraries(fluoride_hooks
        android
        log
)

add_library(voice_isolation SHARED
        voice_isolation.cpp
        rnnoise/celt_lpc.c
        rnnoise/denoise.c
        rnnoise/kiss_fft.c
        rnnoise/nnet.c
        rnnoise/nnet_default.c
        rnnoise/parse_lpcnet_weights.c
        rnnoise/pitch.c
        rnnoise/rnn.c
        rnnoise/rnnoise_data.c
        rnnoise/rnnoise_tables.c
)

target_include_directories(voice_isolation PRIVATE rnnoise)

# the weights are in res/raw/voice_isolation_model.bin
target_compile_definitions(voice_isolation PRIVATE USE_WEIGHTS_FILE)

# also in debug builds, where unoptimized it could not keep up with the microphone
target_compile_options(voice_isolation PRIVATE -O3 -fvisibility=hidden)

target_link_options(voice_isolation PRIVATE
        -Wl,--strip-all
        -Wl,--gc-sections
)
