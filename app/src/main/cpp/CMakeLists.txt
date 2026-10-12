# JNI bridge: libsscore_jni.so = thin Java/Kotlin glue + the sscore static library.
cmake_minimum_required(VERSION 3.22)
project(sscore_jni LANGUAGES CXX)

add_subdirectory(${CMAKE_CURRENT_SOURCE_DIR}/../../../../sscore ${CMAKE_CURRENT_BINARY_DIR}/sscore)

add_library(sscore_jni SHARED sscore_jni.cpp)
target_link_libraries(sscore_jni PRIVATE sscore log)
