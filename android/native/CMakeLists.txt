cmake_minimum_required(VERSION 3.20)
project(executor LANGUAGES CXX ASM)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

add_library(executor SHARED executor.cpp roblox_body.S)
target_link_libraries(executor PRIVATE android log)
# Android 15+ yêu cầu page size 16KB cho native lib
target_link_options(executor PRIVATE -Wl,-z,max-page-size=16384)

# Dobby - hooking arm64 (third_party/dobby)
set(DOBBY_DIR ${CMAKE_CURRENT_LIST_DIR}/../../third_party/dobby)
if(EXISTS ${DOBBY_DIR}/CMakeLists.txt)
  message(STATUS "Thấy third_party/dobby - bật hook Dobby")
  set(DOBBY_BUILD_EXAMPLE OFF CACHE BOOL "" FORCE)
  set(DOBBY_BUILD_TEST OFF CACHE BOOL "" FORCE)
  add_subdirectory(${DOBBY_DIR} ${CMAKE_BINARY_DIR}/dobby)
  target_include_directories(executor PRIVATE ${DOBBY_DIR}/include)
  target_compile_definitions(executor PRIVATE EXECUTOR_HAS_DOBBY)
  target_link_libraries(executor PRIVATE dobby_static)
endif()

# ShadowHook - hooking arm64 (third_party/shadowhook)
set(SH_DIR ${CMAKE_CURRENT_LIST_DIR}/../../third_party/shadowhook/shadowhook/src/main/cpp)
if(EXISTS ${SH_DIR}/CMakeLists.txt)
  message(STATUS "Thấy third_party/shadowhook - bật hook ShadowHook")
  enable_language(C ASM)
  file(GLOB SH_SRC
    ${SH_DIR}/*.c
    ${SH_DIR}/arch/arm64/*.c
    ${SH_DIR}/arch/arm64/*.S
    ${SH_DIR}/common/*.c
    ${SH_DIR}/third_party/*/*.c)
  target_sources(executor PRIVATE ${SH_SRC})
  target_include_directories(executor PRIVATE
    ${SH_DIR} ${SH_DIR}/include ${SH_DIR}/arch/arm64 ${SH_DIR}/common
    ${SH_DIR}/third_party/xdl ${SH_DIR}/third_party/bsd ${SH_DIR}/third_party/lss)
  target_compile_definitions(executor PRIVATE EXECUTOR_HAS_SHADOWHOOK)
endif()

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
