cmake_minimum_required(VERSION 3.22.1)
project(airplay_native C CXX)

set(CMAKE_C_STANDARD 17)
set(CMAKE_CXX_STANDARD 17)

set(CMAKE_C_FLAGS "${CMAKE_C_FLAGS} -ffile-prefix-map=${CMAKE_SOURCE_DIR}=. -ffile-prefix-map=${CMAKE_BINARY_DIR}=. -ffile-prefix-map=${ANDROID_NDK}=.")
set(CMAKE_CXX_FLAGS "${CMAKE_CXX_FLAGS} -ffile-prefix-map=${CMAKE_SOURCE_DIR}=. -ffile-prefix-map=${CMAKE_BINARY_DIR}=. -ffile-prefix-map=${ANDROID_NDK}=.")

# Keep the Android fork's photo/video support and apply upstream 1.73.7
# receiver fixes to a build-local copy of its C sources.
set(UXPLAY_SOURCE "${CMAKE_CURRENT_SOURCE_DIR}/third_party/UxPlay")
set(UXPLAY_BUILD "${CMAKE_CURRENT_BINARY_DIR}/uxplay")
set(UXPLAY_FIXES "${CMAKE_CURRENT_SOURCE_DIR}/patches/uxplay-1.73.7-receiver-fixes.patch")
set_property(DIRECTORY APPEND PROPERTY CMAKE_CONFIGURE_DEPENDS "${UXPLAY_FIXES}")
find_program(UXPLAY_PATCH patch REQUIRED)
file(COPY "${UXPLAY_SOURCE}/lib" DESTINATION "${UXPLAY_BUILD}")
execute_process(
    COMMAND "${UXPLAY_PATCH}" -p1 --batch --input "${UXPLAY_FIXES}"
    WORKING_DIRECTORY "${UXPLAY_BUILD}"
    COMMAND_ERROR_IS_FATAL ANY
)
set(UXPLAY_LIB "${UXPLAY_BUILD}/lib")

set(ISCREEN_MEDIA_FIXES "${CMAKE_CURRENT_SOURCE_DIR}/patches/iscreen-media.patch")
set_property(DIRECTORY APPEND PROPERTY CMAKE_CONFIGURE_DEPENDS "${ISCREEN_MEDIA_FIXES}")
execute_process(
    COMMAND "${UXPLAY_PATCH}" -p1 --batch --input "${ISCREEN_MEDIA_FIXES}"
    WORKING_DIRECTORY "${UXPLAY_BUILD}"
    COMMAND_ERROR_IS_FATAL ANY
)
set(ISCREEN_MIRROR_FIXES "${CMAKE_CURRENT_SOURCE_DIR}/patches/iscreen-mirror.patch")
set_property(DIRECTORY APPEND PROPERTY CMAKE_CONFIGURE_DEPENDS "${ISCREEN_MIRROR_FIXES}")
execute_process(
    COMMAND "${UXPLAY_PATCH}" -p1 --batch --input "${ISCREEN_MIRROR_FIXES}"
    WORKING_DIRECTORY "${UXPLAY_BUILD}"
    COMMAND_ERROR_IS_FATAL ANY
)
set(ISCREEN_PROPERTY_FIXES "${CMAKE_CURRENT_SOURCE_DIR}/patches/iscreen-property.patch")
set_property(DIRECTORY APPEND PROPERTY CMAKE_CONFIGURE_DEPENDS "${ISCREEN_PROPERTY_FIXES}")
execute_process(
    COMMAND "${UXPLAY_PATCH}" -p1 --batch --input "${ISCREEN_PROPERTY_FIXES}"
    WORKING_DIRECTORY "${UXPLAY_BUILD}"
    COMMAND_ERROR_IS_FATAL ANY
)
set(ISCREEN_ACCESS "${CMAKE_CURRENT_SOURCE_DIR}/patches/iscreen-access.patch")
set_property(DIRECTORY APPEND PROPERTY CMAKE_CONFIGURE_DEPENDS "${ISCREEN_ACCESS}")
execute_process(
    COMMAND "${UXPLAY_PATCH}" -p1 --batch --input "${ISCREEN_ACCESS}"
    WORKING_DIRECTORY "${UXPLAY_BUILD}"
    COMMAND_ERROR_IS_FATAL ANY
)
configure_file(iscreen_text_play.h "${UXPLAY_LIB}/iscreen_text_play.h" COPYONLY)

# ---------- OpenSSL (built from source via openssl-cmake) ----------
set(BUILD_OPENSSL ON CACHE BOOL "" FORCE)
set(OPENSSL_BUILD_VERSION "3.5.10" CACHE STRING "" FORCE)
set(OPENSSL_BUILD_HASH "809c73022dfbda5dc7c6c6908cb838d59cbbace61c02f4e6b5cbf0b3c456ca03")
# Keep the pinned submodule unchanged. Use the official release or a verified
# offline archive, with the same digest enforced by ExternalProject for both.
set(OPENSSL_ARCHIVE "openssl-${OPENSSL_BUILD_VERSION}.tar.gz")
set(OPENSSL_SOURCE "https://github.com/openssl/openssl/releases/download/openssl-${OPENSSL_BUILD_VERSION}/${OPENSSL_ARCHIVE}")
if(DEFINED ENV{ISCREEN_OPENSSL_DIR})
    set(OPENSSL_SOURCE "$ENV{ISCREEN_OPENSSL_DIR}/${OPENSSL_ARCHIVE}")
endif()
set(OPENSSL_WRAPPER "${CMAKE_CURRENT_SOURCE_DIR}/third_party/openssl-cmake/cmake/BuildOpenSSL.cmake")
set_property(DIRECTORY APPEND PROPERTY CMAKE_CONFIGURE_DEPENDS "${OPENSSL_WRAPPER}")
file(READ "${OPENSSL_WRAPPER}" wrapper)
string(REPLACE "https://mirror.viaduck.org/openssl/openssl-\${OPENSSL_BUILD_VERSION}.tar.gz"
    "\"\${OPENSSL_SOURCE}\"" verified_wrapper "${wrapper}")
if(verified_wrapper STREQUAL wrapper)
    message(FATAL_ERROR "Unexpected OpenSSL wrapper URL. Review the source and checksum.")
endif()
file(WRITE "${CMAKE_CURRENT_BINARY_DIR}/verified/BuildOpenSSL.cmake" "${verified_wrapper}")
list(PREPEND CMAKE_MODULE_PATH "${CMAKE_CURRENT_BINARY_DIR}/verified")
set(CROSS_ANDROID ON CACHE BOOL "" FORCE)
set(FORWARD_ANDROID_NDK_ROOT "${ANDROID_NDK}" CACHE STRING "" FORCE)
# AGP sets ANDROID_PLATFORM to the app's minimum API for the NDK.
# Compile OpenSSL with the same API to avoid importing newer Android symbols.
if(NOT ANDROID_PLATFORM MATCHES "^android-([0-9]+)$")
    message(FATAL_ERROR "Expected a numeric Android platform, got '${ANDROID_PLATFORM}'")
endif()
set(OPENSSL_ANDROID_API "${CMAKE_MATCH_1}")
set(OPENSSL_PARAMS "-D__ANDROID_API__=${OPENSSL_ANDROID_API}" CACHE STRING "" FORCE)
set(OPENSSL_USE_STATIC_LIBS ON CACHE BOOL "" FORCE)

list(PREPEND CMAKE_MODULE_PATH ${CMAKE_CURRENT_SOURCE_DIR}/cmake)
add_subdirectory(third_party/openssl-cmake "openssl-api-${OPENSSL_ANDROID_API}")

# ---------- libplist (built from submodule source) ----------
set(PLIST_SRC third_party/libplist/src)
set(PLIST_CNARY third_party/libplist/libcnary)

add_library(plist STATIC
    ${PLIST_SRC}/base64.c
    ${PLIST_SRC}/bplist.c
    ${PLIST_SRC}/bytearray.c
    ${PLIST_SRC}/hashtable.c
    ${PLIST_SRC}/jplist.c
    ${PLIST_SRC}/jsmn.c
    ${PLIST_SRC}/oplist.c
    ${PLIST_SRC}/out-default.c
    ${PLIST_SRC}/out-limd.c
    ${PLIST_SRC}/out-plutil.c
    ${PLIST_SRC}/plist.c
    ${PLIST_SRC}/ptrarray.c
    ${PLIST_SRC}/time64.c
    ${PLIST_SRC}/xplist.c
    ${PLIST_CNARY}/cnary.c
    ${PLIST_CNARY}/node.c
    ${PLIST_CNARY}/node_list.c
)
target_include_directories(plist
    PUBLIC third_party/libplist/include
    PRIVATE ${PLIST_SRC} ${PLIST_CNARY}/include
)
target_compile_definitions(plist PRIVATE
    _GNU_SOURCE
    HAVE_STRNDUP
    PACKAGE_VERSION="2.6.0"
)

# ---------- llhttp (embedded in UxPlay) ----------
add_library(llhttp STATIC
    ${UXPLAY_LIB}/llhttp/api.c
    ${UXPLAY_LIB}/llhttp/http.c
    ${UXPLAY_LIB}/llhttp/llhttp.c
)
target_include_directories(llhttp PUBLIC ${UXPLAY_LIB}/llhttp)

# ---------- playfair (embedded in UxPlay) ----------
add_library(playfair STATIC
    ${UXPLAY_LIB}/playfair/hand_garble.c
    ${UXPLAY_LIB}/playfair/modified_md5.c
    ${UXPLAY_LIB}/playfair/omg_hax.c
    ${UXPLAY_LIB}/playfair/playfair.c
    ${UXPLAY_LIB}/playfair/sap_hash.c
)
target_include_directories(playfair PUBLIC ${UXPLAY_LIB}/playfair)

# ---------- UxPlay core (all .c except dnssd.c, replaced by our shim) ----------
set(AIRPLAY_SOURCES
    ${UXPLAY_LIB}/airplay_video.c
    ${UXPLAY_LIB}/byteutils.c
    ${UXPLAY_LIB}/compat.c
    ${UXPLAY_LIB}/crypto.c
    ${UXPLAY_LIB}/fairplay_playfair.c
    ${UXPLAY_LIB}/http_request.c
    ${UXPLAY_LIB}/http_response.c
    ${UXPLAY_LIB}/httpd.c
    ${UXPLAY_LIB}/logger.c
    ${UXPLAY_LIB}/mirror_buffer.c
    ${UXPLAY_LIB}/netutils.c
    ${UXPLAY_LIB}/pairing.c
    ${UXPLAY_LIB}/raop.c
    ${UXPLAY_LIB}/raop_buffer.c
    ${UXPLAY_LIB}/raop_ntp.c
    ${UXPLAY_LIB}/raop_rtp.c
    ${UXPLAY_LIB}/raop_rtp_mirror.c
    ${UXPLAY_LIB}/srp.c
    ${UXPLAY_LIB}/utils.c
)

# ---------- Apple ALAC reference decoder (Apache 2.0) ----------
set(ALAC_DIR ${CMAKE_CURRENT_SOURCE_DIR}/third_party/alac/codec)
set(ALAC_SOURCES
    ${ALAC_DIR}/ALACDecoder.cpp
    ${ALAC_DIR}/ALACBitUtilities.c
    ${ALAC_DIR}/ag_dec.c
    ${ALAC_DIR}/dp_dec.c
    ${ALAC_DIR}/matrix_dec.c
    ${ALAC_DIR}/EndianPortable.c
)

# ---------- Android JNI bridge + dnssd shim ----------
set(BRIDGE_SOURCES
    ${CMAKE_CURRENT_SOURCE_DIR}/android_dnssd_shim.c
    ${CMAKE_CURRENT_SOURCE_DIR}/android_raop_callbacks.c
    ${CMAKE_CURRENT_SOURCE_DIR}/native_bridge.cpp
)

# ---------- Final shared library ----------
add_library(airplay_native SHARED
    ${AIRPLAY_SOURCES}
    ${ALAC_SOURCES}
    ${BRIDGE_SOURCES}
)

target_include_directories(airplay_native PRIVATE
    ${UXPLAY_LIB}
    ${UXPLAY_LIB}/llhttp
    ${UXPLAY_LIB}/playfair
    ${CMAKE_CURRENT_SOURCE_DIR}
    ${ALAC_DIR}
)

target_compile_definitions(airplay_native PRIVATE
    ANDROID
    __STDC_CONSTANT_MACROS
    PLIST_210
    TARGET_RT_LITTLE_ENDIAN=1
)

target_link_libraries(airplay_native
    llhttp
    playfair
    crypto
    plist
    log
    android
)
