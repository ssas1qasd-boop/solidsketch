# JNI bridge: libsscore_jni.so = thin Java/Kotlin glue + the sscore static library.
cmake_minimum_required(VERSION 3.22)
project(sscore_jni LANGUAGES CXX)

add_subdirectory(${CMAKE_CURRENT_SOURCE_DIR}/../../../../sscore ${CMAKE_CURRENT_BINARY_DIR}/sscore)

set(JNI_SRC sscore_jni.cpp)
if(SSCORE_BENCH)  # debug builds: glue for the debug-only Benchmark screen (SsBench)
  list(APPEND JNI_SRC sscore_bench_jni.cpp)
endif()
if(SSCORE_EDITOR)  # debug builds: glue for the debug-only native Editor (SsView, milestone 5)
  list(APPEND JNI_SRC sscore_view_jni.cpp sscore_sketch_jni.cpp sscore_faces_jni.cpp sscore_file_jni.cpp sscore_occt_jni.cpp sscore_sky_jni.cpp)
endif()
add_library(sscore_jni SHARED ${JNI_SRC})
target_link_libraries(sscore_jni PRIVATE sscore log)

if(SS_AI)  # debug builds: the AI engine glue (llama.cpp from GenieX's libraries, opened with dlopen at run time)
  add_library(ss_ai SHARED ${CMAKE_CURRENT_SOURCE_DIR}/../../debug/cpp/ai/ss_ai.cpp)
  target_compile_options(ss_ai PRIVATE -O2)
  target_link_libraries(ss_ai PRIVATE log dl)
endif()

# OpenCASCADE (milestone 8): prebuilt SHARED libraries from scripts/build_occt.sh, linked dynamically (LGPL-2.1 + exception).
# AGP packages every IMPORTED shared library the target links into lib/<abi>/. Absent for an ABI: built without OCCT.
# Fix 3: the shared prefix (SS_OCC_ROOT from Gradle = $SS_OCC_PREFIX/<tag>-ndk30), else the old per-checkout place
set(OCCT_ROOT ${SS_OCC_ROOT}/${ANDROID_ABI})
if(NOT SS_OCC_ROOT OR NOT EXISTS ${OCCT_ROOT}/.done)
  set(OCCT_ROOT ${CMAKE_CURRENT_SOURCE_DIR}/../../../../third_party/occt-android/${ANDROID_ABI})
endif()
if(EXISTS ${OCCT_ROOT}/.done AND NOT "${SSCORE_OCCT}" STREQUAL "OFF")  # -Pocct=off (gradle) builds the control APK without OCCT
  file(GLOB OCCT_SO ${OCCT_ROOT}/lib/libTK*.so)
  set(OCCT_TARGETS "")
  foreach(so ${OCCT_SO})
    get_filename_component(n ${so} NAME_WE)
    add_library(${n} SHARED IMPORTED)
    set_target_properties(${n} PROPERTIES IMPORTED_LOCATION ${so})
    list(APPEND OCCT_TARGETS ${n})
  endforeach()
  add_library(ss_occt STATIC ${CMAKE_CURRENT_SOURCE_DIR}/../../../../sscore/src/occt/ss_occt.cpp
                             ${CMAKE_CURRENT_SOURCE_DIR}/../../../../sscore/src/occt/brep.cpp
                             ${CMAKE_CURRENT_SOURCE_DIR}/../../../../sscore/src/occt/fillet.cpp
                             ${CMAKE_CURRENT_SOURCE_DIR}/../../../../sscore/src/occt/step.cpp)
  target_include_directories(ss_occt PUBLIC ${CMAKE_CURRENT_SOURCE_DIR}/../../../../sscore/include
                                           ${CMAKE_CURRENT_SOURCE_DIR}/../../../../sscore/src/occt
                                           ${OCCT_ROOT}/include/opencascade)
  target_compile_options(ss_occt PRIVATE -O2)
  target_link_libraries(ss_occt PUBLIC sscore ${OCCT_TARGETS})
  target_link_libraries(sscore_jni PRIVATE ss_occt)
  target_compile_definitions(sscore_jni PRIVATE SS_HAVE_OCCT=1)
endif()
