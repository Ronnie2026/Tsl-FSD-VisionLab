cmake_minimum_required(VERSION 3.16)
project(vision_core LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_CXX_EXTENSIONS OFF)

add_library(vision_core STATIC
    src/vision_navigator.cpp
)

target_include_directories(vision_core
    PUBLIC
        ${CMAKE_CURRENT_SOURCE_DIR}/include
)

target_compile_options(vision_core
    PRIVATE
        -Wall
        -Wextra
        -Wpedantic
)

enable_testing()

add_executable(vision_core_tests
    tests/vision_navigator_test.cpp
)

target_link_libraries(vision_core_tests
    PRIVATE
        vision_core
)

add_test(NAME VisionCoreTests COMMAND vision_core_tests)
