cmake_minimum_required(VERSION 3.22.1)
project(celframe_script_v8 LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 20)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)

# Prebuilt V8 monolith downloaded by .github/workflows/build-android-apk.yml
set(V8_ROOT "${CMAKE_CURRENT_SOURCE_DIR}/prebuilt/v8-arm64" CACHE PATH "Path to prebuilt V8 arm64 bundle")

if(NOT EXISTS "${V8_ROOT}/lib/libv8_monolith.a")
    message(FATAL_ERROR
        "Missing ${V8_ROOT}/lib/libv8_monolith.a. "
        "Download the v8-android-arm64.tar.gz release from GitHub Actions workflow 'build-v8-arm64.yml' "
        "and extract it into app/src/main/cpp/prebuilt/v8-arm64/."
    )
endif()

add_library(v8_monolith STATIC IMPORTED GLOBAL)
set_target_properties(v8_monolith PROPERTIES
    IMPORTED_LOCATION "${V8_ROOT}/lib/libv8_monolith.a"
    INTERFACE_INCLUDE_DIRECTORIES "${V8_ROOT}/include"
)

add_library(script_v8 SHARED
    script_v8.cpp
)

target_include_directories(script_v8 PRIVATE
    "${CMAKE_CURRENT_SOURCE_DIR}"
    "${V8_ROOT}/include"
)

target_compile_options(script_v8 PRIVATE
    -O3
    -fvisibility=hidden
    -fno-exceptions
)

# Enforce 16 KB ELF LOAD segment alignment required by Android 15+ / Google Play
target_link_options(script_v8 PRIVATE
    "-Wl,-z,max-page-size=16384"
    "-Wl,--gc-sections"
)

find_library(log-lib log)

target_link_libraries(script_v8 PRIVATE
    v8_monolith
    ${log-lib}
    android
    m
    dl
)
