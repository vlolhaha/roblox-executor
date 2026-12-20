add_library(executor SHARED
  executor.cpp
  api.cpp
  luau.cpp
)

target_include_directories(executor PRIVATE ${CMAKE_CURRENT_SOURCE_DIR})
target_compile_definitions(executor PRIVATE
  UNICODE _UNICODE WIN32_LEAN_AND_MEAN NOMINMAX _CRT_SECURE_NO_WARNINGS)
target_link_libraries(executor PRIVATE winhttp psapi)

# Tuỳ chọn: loadstring cần mã nguồn Luau khớp phiên bản Roblox.
# Tải Luau (https://github.com/luau-lang/luau) vào third_party/luau.
if(EXISTS ${CMAKE_SOURCE_DIR}/third_party/luau/CMakeLists.txt)
  message(STATUS "Thấy third_party/luau - bật loadstring")
  set(LUAU_BUILD_TESTS OFF CACHE BOOL "" FORCE)
  set(LUAU_BUILD_CLI OFF CACHE BOOL "" FORCE)
  add_subdirectory(${CMAKE_SOURCE_DIR}/third_party/luau ${CMAKE_BINARY_DIR}/luau)
  target_compile_definitions(executor PRIVATE EXECUTOR_HAS_LUAU_COMPILER)
  target_link_libraries(executor PRIVATE Luau.Compiler Luau.Ast Luau.VM)
endif()
