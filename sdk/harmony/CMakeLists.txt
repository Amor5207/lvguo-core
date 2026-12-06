cmake_minimum_required(VERSION 3.5.0)
project(lvguo_core_napi)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

# 将 sdk/lvguo_core.h 与各架构 liblvguo_core.so 放入工程 libs/${OHOS_ARCH}/ 下
include_directories(${CMAKE_CURRENT_SOURCE_DIR}/include)

add_library(lvguo_core SHARED IMPORTED)
set_target_properties(lvguo_core PROPERTIES
    IMPORTED_LOCATION "${CMAKE_CURRENT_SOURCE_DIR}/../../../libs/${OHOS_ARCH}/liblvguo_core.so"
)

add_library(lvguo_core_napi SHARED lvguo_core_napi.cpp)
target_link_libraries(lvguo_core_napi PUBLIC
    lvguo_core
    libace_napi.z.so
)
