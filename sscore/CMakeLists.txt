# sscore: SolidSketch modeling core. Plain C++17 with a small C API (include/sscore.h),
# so the engine behind it (CGAL, Manifold, OpenCASCADE) can be swapped without touching the app.
cmake_minimum_required(VERSION 3.22)
project(sscore LANGUAGES CXX)

# header-only dependencies, fetched by scripts/fetch_deps.sh (not in git)
set(SS_THIRD_PARTY ${CMAKE_CURRENT_LIST_DIR}/../third_party)
foreach(dep cgal boost)
  if(NOT EXISTS ${SS_THIRD_PARTY}/${dep}/.done)
    message(FATAL_ERROR "third_party/${dep} is missing or incomplete: run  bash scripts/fetch_deps.sh")
  endif()
endforeach()

add_library(sscore STATIC
  src/sscore.cpp src/api.cpp src/primitives.cpp src/boolean.cpp src/render.cpp src/tests.cpp)
target_include_directories(sscore PUBLIC include)
target_include_directories(sscore SYSTEM PRIVATE ${SS_THIRD_PARTY}/cgal/include ${SS_THIRD_PARTY}/boost)
# Exact kernel without GMP/MPFR: CGAL uses Boost.Multiprecision (cpp_rational) as its exact number type.
target_compile_definitions(sscore PRIVATE CGAL_DISABLE_GMP=1)
target_compile_features(sscore PUBLIC cxx_std_17)
# CGAL at -O0 is very slow; optimise the core even in debug builds (assertions stay on in Debug)
target_compile_options(sscore PRIVATE -O2)
set_target_properties(sscore PROPERTIES POSITION_INDEPENDENT_CODE ON)
