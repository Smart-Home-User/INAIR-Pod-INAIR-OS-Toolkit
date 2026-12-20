cmake_minimum_required(VERSION 3.22.1)
project(inair_input LANGUAGES C)

add_library(inair_input SHARED native_input_grab.c native_trackpad.c native_sealed_apk.c)

# 984: Gradle builds these (they were prebuilt .so files). -O2 even in debug builds, as the old prebuilt files were
# optimized; it comes after CMake's own -O0 for debug builds, so it wins.
target_compile_options(inair_input PRIVATE -Wall -Wextra -Werror -O2)

# USB Camera page: loaded by the app process only (never the privileged helper).
add_library(inair_uvc SHARED native_uvc.c)
target_link_libraries(inair_uvc android jnigraphics)
target_compile_options(inair_uvc PRIVATE -Wall -Wextra -Werror -O2)
