# The launch path's own native library: the JVM entry, the exit report, and the four
# host calls the executor makes. It is deliberately not the old tree's one big
# library: nothing from the renderer, the input bridge or the log capture is here.
cmake_minimum_required(VERSION 3.22)
project(sindbad_jvm C)

add_library(sindbad_jvm SHARED
    jre_launcher.c
    exit_report.c
    stdio_capture.c
    jni_strings.c
    dalvik_env.c
    logger/logger.c
)

target_include_directories(sindbad_jvm PRIVATE ${CMAKE_CURRENT_SOURCE_DIR})
target_compile_options(sindbad_jvm PRIVATE -Wall -Wextra -Wno-unused-parameter)
# liblog for android/log.h, libdl for dlopen/dlsym.
#
# c++_shared is here for the runtime, not for us: this library is pure C, but the JRE
# packs' libjli.so links against libc++_shared.so and the packs do not carry it. The
# old launcher solved this the same way, with `APP_STL := c++_shared` in
# `src/main/jni/Application.mk`, which makes ndk-build ship the NDK's copy in the
# APK's lib/<abi>/. The app's own library directory is in the app's linker namespace,
# which is why the runtime finds it there and nowhere else.
target_link_libraries(sindbad_jvm log dl c++_shared)
