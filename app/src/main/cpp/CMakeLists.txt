cmake_minimum_required(VERSION 3.22.1)
project(mirage_jni CXX)

set(CACTUS_DIR ${CMAKE_CURRENT_SOURCE_DIR}/../../../../third_party/cactus/android-arm64)

add_library(cactus STATIC IMPORTED)
set_target_properties(cactus PROPERTIES
        IMPORTED_LOCATION ${CACTUS_DIR}/libcactus.a
        INTERFACE_INCLUDE_DIRECTORIES ${CACTUS_DIR})

add_library(mirage_jni SHARED mirage_jni.cpp)
target_compile_features(mirage_jni PRIVATE cxx_std_17)
target_link_libraries(mirage_jni PRIVATE cactus jnigraphics log m)
