# For more information about using CMake with Android Studio, read the
# documentation: https://d.android.com/studio/projects/add-native-code.html.
# For more examples on how to use CMake, see https://github.com/android/ndk-samples.

# Sets the minimum CMake version required for this project.
cmake_minimum_required(VERSION 3.22.1)

# Declares the project name. The project name can be accessed via ${ PROJECT_NAME},
# Since this is the top level CMakeLists.txt, the project name is also accessible
# with ${CMAKE_PROJECT_NAME} (both CMake variables are in-sync within the top level
# build script scope).
project("tagJNI") # becomes "libtagJNI.so"

# Creates and names a library, sets it as either STATIC
# or SHARED, and provides the relative paths to its source code.
# You can define multiple libraries, and CMake builds them for you.
# Gradle automatically packages shared libraries with your APK.
#
# In this top level CMakeLists.txt, ${CMAKE_PROJECT_NAME} is used to define
# the target library name; in the sub-module's CMakeLists.txt, ${PROJECT_NAME}
# is preferred for the same purpose.
#
# In order to load a library into your app from Java/Kotlin, you must call
# System.loadLibrary() and pass the name of the library defined here;
# for GameActivity/NativeActivity derived applications, the same library name must be
# used in the AndroidManifest.xml file.
set(taglib_location "${CMAKE_CURRENT_SOURCE_DIR}/taglib")
set(taglib_pkg "${taglib_location}/pkg/${ANDROID_ABI}")
set(taglib_lib "${taglib_pkg}/lib")
set(taglib_include "${taglib_pkg}/include")

set(taglib_file_name libtag.a)
set(taglib_file_path ${taglib_lib}/${taglib_file_name})
set(taglib_lib_name, "taglib")

if (EXISTS ${taglib_file_path} AND EXISTS ${taglib_include})
    add_library(
            "taglib"
            STATIC
            IMPORTED)
    set_target_properties(
            "taglib" PROPERTIES
            IMPORTED_LOCATION
            ${taglib_file_path}
            INTERFACE_INCLUDE_DIRECTORIES
            ${taglib_include})
    set(taglib_target "taglib")
else ()
    message(WARNING
            "Prebuilt TagLib not found at ${taglib_pkg}; building it from source. "
            "Run `./gradlew :vendor:musikr:assembleTaglib` to restore the optimized prebuilt library.")

    set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
    set(VISIBILITY_HIDDEN ON CACHE BOOL "" FORCE)
    set(BUILD_TESTING OFF CACHE BOOL "" FORCE)
    set(BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
    set(BUILD_BINDINGS OFF CACHE BOOL "" FORCE)
    set(WITH_ZLIB OFF CACHE BOOL "" FORCE)
    set(WITH_APE OFF CACHE BOOL "" FORCE)
    set(WITH_ASF OFF CACHE BOOL "" FORCE)
    set(WITH_DSF OFF CACHE BOOL "" FORCE)
    set(WITH_MATROSKA OFF CACHE BOOL "" FORCE)
    set(WITH_MOD OFF CACHE BOOL "" FORCE)
    set(WITH_SHORTEN OFF CACHE BOOL "" FORCE)
    set(WITH_TRUEAUDIO OFF CACHE BOOL "" FORCE)

    add_subdirectory("${taglib_location}" "${CMAKE_CURRENT_BINARY_DIR}/taglib" EXCLUDE_FROM_ALL)
    set(taglib_target "tag")

    set(taglib_fallback_include "${CMAKE_CURRENT_BINARY_DIR}/taglib-include")
    set(taglib_fallback_taglib_include "${taglib_fallback_include}/taglib")
    file(MAKE_DIRECTORY "${taglib_fallback_taglib_include}")
    file(GLOB_RECURSE taglib_source_headers
            "${taglib_location}/taglib/*.h"
            "${taglib_location}/taglib/*.tcc")
    foreach (header IN LISTS taglib_source_headers)
        get_filename_component(header_name "${header}" NAME)
        configure_file("${header}" "${taglib_fallback_taglib_include}/${header_name}" COPYONLY)
    endforeach ()
    set(taglib_source_include_dirs "${taglib_fallback_include}")
endif ()
add_library(${CMAKE_PROJECT_NAME} SHARED
        # List C/C++ source files with relative paths to this CMakeLists.txt.
        taglib_jni.cpp
        JInputStream.cpp
        JTagMap.cpp
        JMetadataBuilder.cpp
        JClassRef.cpp
        JObjectRef.cpp
        JStringRef.cpp
        JByteArrayRef.cpp
)
if (DEFINED taglib_source_include_dirs)
    target_include_directories(${CMAKE_PROJECT_NAME}
            PRIVATE
            ${taglib_source_include_dirs})
endif ()
target_compile_options(${CMAKE_PROJECT_NAME}
        PRIVATE
        "-O3"
        "-g0"
        "-flto"
        "-ffunction-sections"
        "-fdata-sections"
        "-fvisibility=hidden"
        "-fvisibility-inlines-hidden")

target_link_options(${CMAKE_PROJECT_NAME}
        # @Tolriq found that these flags can reduce the size of the linked
        # taglib + jni shim shared library. Kudos to them.
        # https://github.com/taglib/taglib/issues/1212#issuecomment-2326456903
        # Additionally, enable 16kb page size. I believe taglib can support this fine,
        # as a cursory glance indicates that it doesn't hardcode any page sizes.
        PRIVATE "-Wl,--exclude-libs,ALL"
        PRIVATE "-Wl,--gc-sections"
        PRIVATE "-Wl,--icf=all"
        PRIVATE "-Wl,--strip-debug"
        PRIVATE "-Wl,-z,max-page-size=16384"
        PRIVATE "-flto")

# Specifies libraries CMake should link to your target library. You
# can link libraries from various origins, such as libraries defined in this
# build script, prebuilt third-party libraries, or Android system libraries.
target_link_libraries(${CMAKE_PROJECT_NAME}
        # List libraries link to the target library
        PRIVATE android
        PRIVATE log
        PRIVATE ${taglib_target})
