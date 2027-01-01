# The window: EGL, the surface, and input. Lifted from Sindbad 10.8.11's
# ZalithLauncher/src/main/jni, which built it as five ndk-build modules
# (pojavexec, exithook, pojavexec_awt, driver_helper, mojoexec). The split is kept,
# because the split is load-bearing: `sdl_dlopen_hook.c` has its own JNI_OnLoad and
# cannot share a library with `input_bridge_v3.c`, which has another.
#
# What it does, in the order a launch hits it: the game process asks for a GL
# context, egl_bridge makes one on the Activity's Surface, ctxbridges decides which
# EGL implementation answers (system EGL, LTW's own, VirGL, OSMesa), input_bridge_v3
# feeds the game the touches and keys it gets from the view, and frame_marker says
# when a real frame has been drawn - which is the difference between "the process is
# alive" and "the game is on screen".
cmake_minimum_required(VERSION 3.22)
project(sindbad_window C)

set(WINDOW_COMMON_INCLUDES
    ${CMAKE_CURRENT_SOURCE_DIR}
    ${CMAKE_CURRENT_SOURCE_DIR}/..
    ${CMAKE_CURRENT_SOURCE_DIR}/mojoexec/include
    ${CMAKE_CURRENT_SOURCE_DIR}/third_party/bytehook/include
)

# --- mojoexec ---------------------------------------------------------------
# MojoLauncher/mojoexec, MIT, an unmodified copy of commit 52e770a66. Their own
# CMake target is used as-is. Their sources use `bool` without including
# <stdbool.h>, which the old Android.mk also worked around with -include, so the
# flag is set here rather than in their file.
set(CMAKE_C_FLAGS "${CMAKE_C_FLAGS} -include stdbool.h")
add_subdirectory(mojoexec)

# --- bytehook ---------------------------------------------------------------
# com.bytedance:bytehook 1.0.10 (Apache-2.0), the PLT hook the SDL hook uses. The
# old tree pulled it from Gradle as a prefab module; this library is built by CMake
# outside Gradle, so the header and the four .so files are vendored beside this
# file. aar sha256 9477c1168eeb2697d5d95211148f30653a17c3dba877592c85fe149a22babee4
add_library(bytehook SHARED IMPORTED)
set_target_properties(bytehook PROPERTIES
    IMPORTED_LOCATION "${CMAKE_CURRENT_SOURCE_DIR}/third_party/bytehook/${ANDROID_ABI}/libbytehook.so"
    IMPORTED_NO_SONAME TRUE)

# --- pojavexec -> libsindbad_window -----------------------------------------
add_library(sindbad_window SHARED
    bigcoreaffinity.c
    egl_bridge.c
    input_bridge_v3.c
    java_exec_hooks.c
    lwjgl_dlopen_hook.c
    mojoexec_bridge.c
    frame_marker.c
    utils.c
    stdio_is.c
    driver_helper/driver_helper.c
    driver_helper/nsbypass.c
    ctxbridges/br_loader.c
    ctxbridges/egl_loader.c
    ctxbridges/gl_bridge.c
    ctxbridges/osm_bridge.c
    ctxbridges/osmesa_loader.c
    ctxbridges/swap_interval_no_egl.c
    ctxbridges/virgl_bridge.c
    glfw/event_wait.c
    glfw/glfw_event_wait.c
    environ/environ.c
    # The log the window writes goes to the same file as the JVM's. It is compiled
    # into each library, which is what the old tree did: one logger.c per module.
    ../logger/logger.c
)
target_include_directories(sindbad_window PRIVATE ${WINDOW_COMMON_INCLUDES})
# --export-dynamic is the lld spelling of the old Android.mk's -rdynamic; lld
# rejects -rdynamic itself. The game process resolves symbols back into this
# library through dlsym(RTLD_DEFAULT, ...), so they have to be exported.
target_link_options(sindbad_window PRIVATE "-Wl,--export-dynamic")
target_compile_options(sindbad_window PRIVATE -Wall -Wextra -Wno-unused-parameter)
target_link_libraries(sindbad_window log dl android EGL GLESv2 c++_shared mojoexec)
if(ANDROID_ABI STREQUAL "arm64-v8a")
    target_compile_definitions(sindbad_window PRIVATE CUSTOM_VKDRIVER_POSSIBLE)
endif()

# --- exithook -> libsindbad_exithook ----------------------------------------
# The SDL and exit hooks. Separate library because sdl_dlopen_hook.c defines
# JNI_OnLoad and so does input_bridge_v3.c.
add_library(sindbad_exithook SHARED
    exit_hook.c
    sdl_hook.c
    sdl_dlopen_hook.c
)
target_include_directories(sindbad_exithook PRIVATE ${WINDOW_COMMON_INCLUDES})
target_link_options(sindbad_exithook PRIVATE "-Wl,--export-dynamic")
target_compile_options(sindbad_exithook PRIVATE -Wall -Wextra -Wno-unused-parameter)
target_link_libraries(sindbad_exithook log dl android bytehook sindbad_window)

# --- pojavexec_awt -> libsindbad_awt ----------------------------------------
# The AWT bridge, loaded by the runtime's own class loader rather than by the
# game's, which is why it is its own library with its own JNI_OnLoad.
add_library(sindbad_awt SHARED awt_bridge.c)
target_include_directories(sindbad_awt PRIVATE ${WINDOW_COMMON_INCLUDES})
target_compile_options(sindbad_awt PRIVATE -Wall -Wextra -Wno-unused-parameter)
target_link_libraries(sindbad_awt log dl android)
