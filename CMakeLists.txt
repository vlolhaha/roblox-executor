cmake_minimum_required(VERSION 3.20)
project(roblox_executor LANGUAGES CXX)

if(NOT WIN32)
  message(FATAL_ERROR "Chỉ build trên Windows x64.")
endif()

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

if(MSVC)
  add_compile_options(/utf-8 /EHsc /W3)
endif()

add_subdirectory(injector)
add_subdirectory(executor)
