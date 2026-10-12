# sscore: SolidSketch modeling core. Plain C++17 with a small C API (include/sscore.h),
# so the engine behind it (CGAL, Manifold, OpenCASCADE) can be swapped without touching the app.
cmake_minimum_required(VERSION 3.22)
project(sscore LANGUAGES CXX)

add_library(sscore STATIC src/sscore.cpp)
target_include_directories(sscore PUBLIC include)
target_compile_features(sscore PUBLIC cxx_std_17)
set_target_properties(sscore PROPERTIES POSITION_INDEPENDENT_CODE ON)
