cmake_minimum_required(VERSION 3.22.1)
project("nexotool_engine" LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_CXX_EXTENSIONS OFF)

# Platform-independent C++17 core (compiled both for Android arm64-v8a NDK and host unit tests)
add_library(
    nexotool_core
    STATIC
    "${CMAKE_CURRENT_SOURCE_DIR}/timeline_planner.cpp"
    "${CMAKE_CURRENT_SOURCE_DIR}/batch_queue_planner.cpp"
    "${CMAKE_CURRENT_SOURCE_DIR}/audio_dsp.cpp"
    "${CMAKE_CURRENT_SOURCE_DIR}/container_metadata.cpp"
)

set_target_properties(nexotool_core PROPERTIES POSITION_INDEPENDENT_CODE ON)
target_include_directories(nexotool_core PUBLIC "${CMAKE_CURRENT_SOURCE_DIR}")

if(MSVC)
    target_compile_options(nexotool_core PRIVATE /W4)
else()
    target_compile_options(
        nexotool_core
        PRIVATE
        -Wall -Wextra -Wpedantic
        $<$<CONFIG:Release>:-O3>
        $<$<CONFIG:Release>:-flto>
    )
    if(ANDROID AND CMAKE_ANDROID_ARCH_ABI STREQUAL "arm64-v8a")
        # Snapdragon 778G (Cortex-A78): ARMv8.2-A + FP16 + DotProd + NEON SIMD
        target_compile_options(nexotool_core PRIVATE -march=armv8.2-a+fp16+dotprod)
    endif()
endif()

if(ANDROID)
    add_library(
        nexotool_engine
        SHARED
        "${CMAKE_CURRENT_SOURCE_DIR}/nexotool_jni.cpp"
    )

    target_include_directories(nexotool_engine PRIVATE "${CMAKE_CURRENT_SOURCE_DIR}")
    target_compile_options(
        nexotool_engine
        PRIVATE
        -Wall -Wextra -Wpedantic
        $<$<CONFIG:Release>:-O3>
        $<$<CONFIG:Release>:-flto>
    )
    if(CMAKE_ANDROID_ARCH_ABI STREQUAL "arm64-v8a")
        target_compile_options(nexotool_engine PRIVATE -march=armv8.2-a+fp16+dotprod)
    endif()

    # Required for Android 15+/targetSdk 35+ 16 KB memory page-size compatibility
    target_link_options(
        nexotool_engine
        PRIVATE
        "-Wl,-z,max-page-size=16384"
        $<$<CONFIG:Release>:-flto>
    )

    target_link_libraries(
        nexotool_engine
        PRIVATE
        nexotool_core
    )

    find_library(log-lib log)
    if(log-lib)
        target_link_libraries(nexotool_engine PRIVATE ${log-lib})
    endif()
endif()

option(NEXOTOOL_BUILD_TESTS "Build standalone C++17 unit tests" OFF)
if(NEXOTOOL_BUILD_TESTS AND NOT ANDROID)
    enable_testing()
    add_executable(
        nexotool_core_test
        "${CMAKE_CURRENT_SOURCE_DIR}/tests/nexotool_core_test.cpp"
    )
    target_link_libraries(nexotool_core_test PRIVATE nexotool_core)
    if(MSVC)
        target_compile_options(nexotool_core_test PRIVATE /W4)
    else()
        target_compile_options(nexotool_core_test PRIVATE -Wall -Wextra -Wpedantic)
    endif()
    add_test(NAME nexotool_core_test COMMAND nexotool_core_test)
endif()
