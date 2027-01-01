# The launch path's own native library: the JVM entry, the exit report, and the four
# host calls the executor makes. It is deliberately not the old tree's one big
# library: nothing from the renderer, the input bridge or the log capture is here.
cmake_minimum_required(VERSION 3.22)
project(sindbad_jvm C)

add_library(sindbad_jvm SHARED
    jre_launcher.c
    exit_report.c
    jni_strings.c
    dalvik_env.c
    logger/logger.c
)

target_include_directories(sindbad_jvm PRIVATE ${CMAKE_CURRENT_SOURCE_DIR})
target_compile_options(sindbad_jvm PRIVATE -Wall -Wextra -Wno-unused-parameter)
# liblog for android/log.h, libdl for dlopen/dlsym.
target_link_libraries(sindbad_jvm log dl)
