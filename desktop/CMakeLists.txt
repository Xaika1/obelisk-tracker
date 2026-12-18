cmake_minimum_required(VERSION 3.21)
file(STRINGS "${CMAKE_SOURCE_DIR}/../gradle.properties" OT_VERSION_LINE REGEX "^appVersionName=")
string(REPLACE "appVersionName=" "" OT_VERSION "${OT_VERSION_LINE}")
project(obelisk-tracker VERSION ${OT_VERSION} LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_AUTOMOC ON)
set(CMAKE_AUTORCC ON)
if(NOT CMAKE_BUILD_TYPE)
  set(CMAKE_BUILD_TYPE Release)
endif()

find_package(PkgConfig REQUIRED)
pkg_check_modules(QRENCODE REQUIRED IMPORTED_TARGET libqrencode)
find_package(Qt6 REQUIRED COMPONENTS Core Gui Network Qml Quick QuickControls2 DBus Test WebEngineCore WebEngineQuick)

file(GLOB obelisk-tracker_sources CONFIGURE_DEPENDS src/*.cpp src/*.h)
list(REMOVE_ITEM obelisk-tracker_sources ${CMAKE_SOURCE_DIR}/src/main.cpp)
add_library(obelisk-tracker_core STATIC ${obelisk-tracker_sources})
target_include_directories(obelisk-tracker_core PUBLIC src)
target_link_libraries(obelisk-tracker_core PUBLIC
  Qt6::Core Qt6::Gui Qt6::Network Qt6::Qml Qt6::Quick Qt6::QuickControls2 Qt6::DBus
  Qt6::WebEngineCore Qt6::WebEngineQuick PkgConfig::QRENCODE)
target_compile_definitions(obelisk-tracker_core PUBLIC OT_SOURCE_WEB="${CMAKE_SOURCE_DIR}/../web" OT_VERSION="${OT_VERSION}")
target_compile_options(obelisk-tracker_core PUBLIC -Wall -Wextra)

add_executable(obelisk-tracker src/main.cpp src/resources.qrc)
target_link_libraries(obelisk-tracker PRIVATE obelisk-tracker_core)

enable_testing()
add_executable(obelisk-tracker_tests tests/obelisk-tracker_tests.cpp src/resources.qrc)
target_link_libraries(obelisk-tracker_tests PRIVATE obelisk-tracker_core Qt6::Test)
add_test(NAME obelisk-tracker_tests COMMAND obelisk-tracker_tests)
set_tests_properties(obelisk-tracker_tests PROPERTIES ENVIRONMENT QT_QPA_PLATFORM=offscreen)

include(GNUInstallDirs)
install(TARGETS obelisk-tracker RUNTIME DESTINATION ${CMAKE_INSTALL_BINDIR})
install(FILES share/obelisk-tracker.desktop DESTINATION ${CMAKE_INSTALL_DATADIR}/applications)
install(FILES share/obelisk-tracker.svg DESTINATION ${CMAKE_INSTALL_DATADIR}/icons/hicolor/scalable/apps)
install(FILES LICENSE DESTINATION ${CMAKE_INSTALL_DATADIR}/licenses/obelisk-tracker)
install(DIRECTORY ../web/ DESTINATION ${CMAKE_INSTALL_DATADIR}/obelisk-tracker/web
  PATTERN test EXCLUDE PATTERN package.json EXCLUDE PATTERN node_modules EXCLUDE)
