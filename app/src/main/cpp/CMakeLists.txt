cmake_minimum_required(VERSION 3.22)

project(mobicore C CXX)

set(CMAKE_C_STANDARD 99)
set(CMAKE_CXX_STANDARD 17)

set(LIBMOBI_DIR ${CMAKE_CURRENT_SOURCE_DIR}/libmobi)

# libmobi (LGPL-3.0-or-later), using Android system zlib and internal xmlwriter.
add_library(mobi STATIC
        ${LIBMOBI_DIR}/src/buffer.c
        ${LIBMOBI_DIR}/src/compression.c
        ${LIBMOBI_DIR}/src/debug.c
        ${LIBMOBI_DIR}/src/encryption.c
        ${LIBMOBI_DIR}/src/index.c
        ${LIBMOBI_DIR}/src/memory.c
        ${LIBMOBI_DIR}/src/meta.c
        ${LIBMOBI_DIR}/src/opf.c
        ${LIBMOBI_DIR}/src/parse_rawml.c
        ${LIBMOBI_DIR}/src/randombytes.c
        ${LIBMOBI_DIR}/src/read.c
        ${LIBMOBI_DIR}/src/sha1.c
        ${LIBMOBI_DIR}/src/structure.c
        ${LIBMOBI_DIR}/src/util.c
        ${LIBMOBI_DIR}/src/write.c
        ${LIBMOBI_DIR}/src/xmlwriter.c)

target_include_directories(mobi PUBLIC ${LIBMOBI_DIR}/src)
target_compile_definitions(mobi PRIVATE
        USE_XMLWRITER
        USE_ENCRYPTION
        PACKAGE_VERSION="0.12")
target_link_libraries(mobi PUBLIC z)

# JNI bridge + EPUB writer (miniz is only compiled here for zip writing).
add_library(mobicore SHARED
        mobicore.cpp
        mobi_epub_writer.c
        ${LIBMOBI_DIR}/src/miniz.c)

target_include_directories(mobicore PRIVATE ${LIBMOBI_DIR}/src ${CMAKE_CURRENT_SOURCE_DIR})
target_compile_definitions(mobicore PRIVATE MINIZ_NO_ZLIB_COMPATIBLE_NAMES)
target_link_libraries(mobicore PRIVATE mobi z log)

# 16 KB page size support (required on Android 15+ / 16 KB devices).
target_link_options(mobicore PRIVATE "-Wl,-z,max-page-size=16384")

