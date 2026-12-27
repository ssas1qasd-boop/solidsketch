# JNI bridge: libsscore_jni.so = thin Java/Kotlin glue + the sscore static library.
cmake_minimum_required(VERSION 3.22)
project(sscore_jni LANGUAGES CXX)

add_subdirectory(${CMAKE_CURRENT_SOURCE_DIR}/../../../../sscore ${CMAKE_CURRENT_BINARY_DIR}/sscore)

set(JNI_SRC sscore_jni.cpp)
if(SSCORE_BENCH)  # debug builds: glue for the debug-only Benchmark screen (SsBench)
  list(APPEND JNI_SRC sscore_bench_jni.cpp)
endif()
if(SSCORE_EDITOR)  # debug builds: glue for the debug-only native Editor (SsView, milestone 5)
  list(APPEND JNI_SRC sscore_view_jni.cpp sscore_sketch_jni.cpp sscore_faces_jni.cpp sscore_file_jni.cpp sscore_occt_jni.cpp sscore_sky_jni.cpp sscore_clay_jni.cpp)
endif()
add_library(sscore_jni SHARED ${JNI_SRC})
target_link_libraries(sscore_jni PRIVATE sscore log)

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

# Stage 5 LoRA per role (owner 2026-12-07): llama.cpp (MIT) for the workers' small model with run-time role adapters,
# DEBUG builds only (SSCORE_EDITOR); its own library libss_llama.so (JNI class com.solidsketchapp.app.ai.SsLlama).
set(SS_LLAMA_DIR ${CMAKE_CURRENT_SOURCE_DIR}/../../../../third_party/llama.cpp)
if(SSCORE_EDITOR AND EXISTS ${SS_LLAMA_DIR}/.done)
  set(LLAMA_BUILD_COMMON OFF CACHE BOOL "" FORCE)
  set(LLAMA_BUILD_TESTS OFF CACHE BOOL "" FORCE)
  set(LLAMA_BUILD_TOOLS OFF CACHE BOOL "" FORCE)
  set(LLAMA_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
  set(LLAMA_BUILD_SERVER OFF CACHE BOOL "" FORCE)
  set(LLAMA_BUILD_APP OFF CACHE BOOL "" FORCE)
  set(LLAMA_CURL OFF CACHE BOOL "" FORCE)
  set(LLAMA_OPENSSL OFF CACHE BOOL "" FORCE)
  set(GGML_NATIVE OFF CACHE BOOL "" FORCE)
  set(GGML_OPENMP OFF CACHE BOOL "" FORCE)
  set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
  add_subdirectory(${SS_LLAMA_DIR} ${CMAKE_CURRENT_BINARY_DIR}/llama EXCLUDE_FROM_ALL)
  add_library(ss_llama SHARED ss_llama_jni.cpp)
  target_link_libraries(ss_llama PRIVATE llama log)
  target_compile_options(ss_llama PRIVATE -O2)
endif()

# NPU LoRA per role (owner 2026-12-07): Qualcomm Genie (QAIRT 2.52, "AI Stack License", object code in our app only) for
# the team's role adapters on the NPU, DEBUG builds only; libss_genie.so dlopens libGenie.so (debug jniLibs, arm64).
# Headers + library from scripts/fetch_genie.sh (git-ignored); without them nothing is built.
set(SS_GENIE_DIR ${CMAKE_CURRENT_SOURCE_DIR}/../../../../third_party/genie)
if(SSCORE_EDITOR AND EXISTS ${SS_GENIE_DIR}/.done)
  add_library(ss_genie SHARED ss_genie_jni.cpp)
  target_include_directories(ss_genie PRIVATE ${SS_GENIE_DIR}/include)
  target_link_libraries(ss_genie PRIVATE log dl)
  target_compile_options(ss_genie PRIVATE -O2)
endif()
