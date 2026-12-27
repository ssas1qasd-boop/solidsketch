# sscore: SolidSketch modeling core. Plain C++17 with a small C API (include/sscore.h),
# so the engine behind it (CGAL, Manifold, OpenCASCADE) can be swapped without touching the app.
cmake_minimum_required(VERSION 3.22)
project(sscore LANGUAGES CXX)

# SSCORE_BENCH: the milestone 4 engine benchmark (debug builds only; release must not contain it)
option(SSCORE_BENCH "build the engine benchmark (sscore_bench_*)" OFF)

# dependencies fetched by scripts/fetch_deps.sh (not in git)
set(SS_THIRD_PARTY ${CMAKE_CURRENT_LIST_DIR}/../third_party)
foreach(dep cgal boost manifold clipper2)
  if(NOT EXISTS ${SS_THIRD_PARTY}/${dep}/.done)
    message(FATAL_ERROR "third_party/${dep} is missing or incomplete: run  bash scripts/fetch_deps.sh")
  endif()
endforeach()

# Clipper2 (Boost Software License 1.0), M10 Fix 2: its own target, the one copy in the APK, used by Manifold's
# CrossSection and by skycore (2D offsets and booleans on slices). Not part of the OpenCASCADE build.
file(GLOB SS_CLIPPER2_SRC ${SS_THIRD_PARTY}/clipper2/src/*.cpp)
add_library(clipper2 STATIC ${SS_CLIPPER2_SRC})
target_include_directories(clipper2 SYSTEM PUBLIC ${SS_THIRD_PARTY}/clipper2/include)
target_compile_features(clipper2 PUBLIC cxx_std_17)
target_compile_options(clipper2 PRIVATE -O2 -w)
set_target_properties(clipper2 PROPERTIES POSITION_INDEPENDENT_CODE ON)

# Manifold (Apache-2.0), milestone 4 second boolean engine: its core sources, no TBB (MANIFOLD_PAR=-1), no OBJ file I/O;
# M10 Fix 2: with CrossSection (its Clipper2 backend) on the Clipper2 above.
file(GLOB SS_MANIFOLD_SRC ${SS_THIRD_PARTY}/manifold/src/*.cpp)
add_library(manifold_core STATIC ${SS_MANIFOLD_SRC} ${SS_THIRD_PARTY}/manifold/src/cross_section/cross_section.cpp)
target_link_libraries(manifold_core PUBLIC clipper2)
target_include_directories(manifold_core SYSTEM PUBLIC ${SS_THIRD_PARTY}/manifold/include)
target_compile_definitions(manifold_core PUBLIC MANIFOLD_PAR=-1 MANIFOLD_NO_IOSTREAM MANIFOLD_NO_FILESYSTEM)
target_compile_features(manifold_core PUBLIC cxx_std_17)
target_compile_options(manifold_core PRIVATE -O2 -w)
set_target_properties(manifold_core PROPERTIES POSITION_INDEPENDENT_CODE ON)

set(SS_SRC src/sscore.cpp src/api.cpp src/primitives.cpp src/boolean.cpp src/manifold_engine.cpp src/auto_boolean.cpp src/view.cpp src/sketch.cpp src/regions.cpp src/sketch_edit.cpp src/face.cpp src/surfaces.cpp src/transform.cpp src/facemove.cpp src/encode.cpp src/render.cpp src/fillet_tools.cpp src/draft.cpp src/shell.cpp src/revolve.cpp src/sweep.cpp src/scene.cpp src/lattice.cpp src/clay.cpp
    src/tests.cpp)
if(SSCORE_BENCH)
  list(APPEND SS_SRC src/bench.cpp)
endif()
# skycore (M10 Sky mode): its own target on Manifold and Clipper2; sscore links it (C API include/sscore_sky.h)
add_library(skycore STATIC src/sky.cpp src/sky_2d.cpp src/sky_slicer.cpp src/sky_contact.cpp)  # K4 (agent B): sky_slicer.cpp; K7 (agent D): sky_contact.cpp
target_include_directories(skycore PUBLIC include)
target_include_directories(skycore SYSTEM PRIVATE ${SS_THIRD_PARTY}/cgal/include ${SS_THIRD_PARTY}/boost)
target_link_libraries(skycore PUBLIC manifold_core clipper2)
target_compile_definitions(skycore PRIVATE CGAL_DISABLE_GMP=1)
target_compile_features(skycore PUBLIC cxx_std_17)
target_compile_options(skycore PRIVATE -O2)
set_target_properties(skycore PROPERTIES POSITION_INDEPENDENT_CODE ON)

add_library(sscore STATIC ${SS_SRC})
target_include_directories(sscore PUBLIC include)
target_include_directories(sscore SYSTEM PRIVATE ${SS_THIRD_PARTY}/cgal/include ${SS_THIRD_PARTY}/boost)
target_link_libraries(sscore PRIVATE manifold_core PUBLIC skycore)
# Exact kernel without GMP/MPFR: CGAL uses Boost.Multiprecision (cpp_rational) as its exact number type.
target_compile_definitions(sscore PRIVATE CGAL_DISABLE_GMP=1)
target_compile_features(sscore PUBLIC cxx_std_17)
# CGAL at -O0 is very slow; optimise the core even in debug builds (assertions stay on in Debug)
target_compile_options(sscore PRIVATE -O2)
set_target_properties(sscore PROPERTIES POSITION_INDEPENDENT_CODE ON)
