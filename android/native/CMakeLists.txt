cmake_minimum_required(VERSION 3.20)
project(executor LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

add_library(executor SHARED executor.cpp hook.cpp)
target_link_libraries(executor PRIVATE android log)
# Android 15+ yêu cầu page size 16KB cho native lib
target_link_options(executor PRIVATE -Wl,-z,max-page-size=16384)

# Tuỳ chọn: bundle Luau compiler (khớp phiên bản bytecode của Roblox).
# Tải Luau vào roblox-executor/third_party/luau.
set(LUAU_DIR ${CMAKE_CURRENT_LIST_DIR}/../../third_party/luau)
if(EXISTS ${LUAU_DIR}/CMakeLists.txt)
  message(STATUS "Thấy third_party/luau - bật loadstring")
  set(LUAU_BUILD_TESTS OFF CACHE BOOL "" FORCE)
  set(LUAU_BUILD_CLI OFF CACHE BOOL "" FORCE)
  add_subdirectory(${LUAU_DIR} ${CMAKE_BINARY_DIR}/luau)
  target_compile_definitions(executor PRIVATE EXECUTOR_HAS_LUAU_COMPILER)
  target_link_libraries(executor PRIVATE Luau.Compiler Luau.Ast Luau.VM)
endif()
