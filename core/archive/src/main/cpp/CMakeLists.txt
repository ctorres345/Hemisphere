# rar.c and the part of libarchive that reads rar, as one library (README.md). The unit tests run the same files
# built for the computer they run on: buildHostRar in core/archive/build.gradle.kts, which takes every .c file here too.
cmake_minimum_required(VERSION 3.31)
project(hemisphere-rar C)

file(GLOB sources CONFIGURE_DEPENDS *.c libarchive/*.c)
add_library(hemisphere-rar SHARED ${sources})
target_include_directories(hemisphere-rar PRIVATE . libarchive)
target_compile_definitions(hemisphere-rar PRIVATE PLATFORM_CONFIG_H="config.h" _FORTIFY_SOURCE=2)
target_compile_options(hemisphere-rar PRIVATE
    -std=gnu11 -O2 -fvisibility=hidden -ffunction-sections -fdata-sections -fstack-protector-strong
    # The same bytes wherever the project is built (ADR 0003).
    -ffile-prefix-map=${CMAKE_CURRENT_SOURCE_DIR}=.)
target_link_options(hemisphere-rar PRIVATE
    -Wl,--gc-sections -Wl,--build-id=none -Wl,--hash-style=gnu -Wl,-z,relro,-z,now
    # Only what rar.c gives Java is seen from outside.
    -Wl,--version-script=${CMAKE_CURRENT_SOURCE_DIR}/exports.map)
set_target_properties(hemisphere-rar PROPERTIES LINK_DEPENDS ${CMAKE_CURRENT_SOURCE_DIR}/exports.map)
