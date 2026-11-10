# JNI bridge: libsscore_jni.so = thin Java/Kotlin glue + the sscore static library.
cmake_minimum_required(VERSION 3.22)
project(sscore_jni LANGUAGES CXX)

add_subdirectory(${CMAKE_CURRENT_SOURCE_DIR}/../../../../sscore ${CMAKE_CURRENT_BINARY_DIR}/sscore)

set(JNI_SRC sscore_jni.cpp)
if(SSCORE_BENCH)  # debug builds: glue for the debug-only Benchmark screen (SsBench)
  list(APPEND JNI_SRC sscore_bench_jni.cpp)
endif()
if(SSCORE_EDITOR)  # debug builds: glue for the debug-only native Editor (SsView, milestone 5)
  list(APPEND JNI_SRC sscore_view_jni.cpp sscore_sketch_jni.cpp sscore_faces_jni.cpp sscore_file_jni.cpp)
endif()
add_library(sscore_jni SHARED ${JNI_SRC})
target_link_libraries(sscore_jni PRIVATE sscore log)
