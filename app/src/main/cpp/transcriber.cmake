# CrispASR を最上位プロジェクトとしてビルドし、その最後に JNI ライブラリを足すための設定。
#
# CrispASR の CMake は CMAKE_SOURCE_DIR を自分のルートだと仮定している（examples/ や
# third_party/ を直接参照する）ため、add_subdirectory で取り込むとビルドできない。
# そこで Gradle の cmake.path を third_party/CrispASR/CMakeLists.txt に向け、
# -DCMAKE_PROJECT_TOP_LEVEL_INCLUDES でこのファイルを最初の project() の直後に読み込ませる。
# CrispASR 本体のソースは変更しない。

# --- CrispASR / ggml のオプション ---
set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)   # libggml.so の衝突を避け、静的リンクにする
set(CRISPASR_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(CRISPASR_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(CRISPASR_BUILD_SERVER OFF CACHE BOOL "" FORCE)
set(CRISPASR_CURL OFF CACHE BOOL "" FORCE)
set(CRISPASR_SDL2 OFF CACHE BOOL "" FORCE)
set(CRISPASR_FFMPEG OFF CACHE BOOL "" FORCE)
set(CRISPASR_OPUS OFF CACHE BOOL "" FORCE)        # ビルド中にネットワーク取得させない
set(CRISPASR_OPUS_FETCH OFF CACHE BOOL "" FORCE)
set(CRISPASR_AMR_FETCH OFF CACHE BOOL "" FORCE)
set(CRISPASR_NO_C2PA_NATIVE ON CACHE BOOL "" FORCE) # c2pa-audio サブモジュールは取得しない
set(GGML_NATIVE OFF CACHE BOOL "" FORCE)
set(GGML_OPENMP OFF CACHE BOOL "" FORCE)          # ggml 側は自前のスレッドプールを使う
# x86_64 はエミュレーター確認用。GGML_NATIVE=OFF だと AVX 系がすべて無効になり、
# 実機の数十倍遅くなって測定の意味がなくなるため、PC の CPU で一般的な命令を有効にする。
if(ANDROID_ABI STREQUAL "x86_64")
    set(GGML_SSE42 ON CACHE BOOL "" FORCE)
    set(GGML_AVX ON CACHE BOOL "" FORCE)
    set(GGML_AVX2 ON CACHE BOOL "" FORCE)
    set(GGML_FMA ON CACHE BOOL "" FORCE)
    set(GGML_F16C ON CACHE BOOL "" FORCE)
    set(GGML_BMI2 ON CACHE BOOL "" FORCE)
endif()

get_filename_component(LT_CPP_DIR "${CMAKE_CURRENT_LIST_FILE}" DIRECTORY)

# JNI ライブラリは、CrispASR のターゲットが全部できたあと（ディレクトリ処理の最後）に作る
function(lt_add_jni_target)
    add_library(transcriber_jni SHARED "${LT_CPP_DIR}/transcriber_jni.cpp")
    target_include_directories(transcriber_jni PRIVATE "${CMAKE_SOURCE_DIR}/include")
    target_link_libraries(transcriber_jni PRIVATE crispasr-lib log android)
    # 不要シンボルの除去と 16KB ページ対応
    target_link_options(transcriber_jni PRIVATE -Wl,--gc-sections -Wl,-z,max-page-size=16384)
    # CrispASR 内の OpenMP（メルスペクトログラム計算）は libomp を静的リンクして同梱を不要にする
    target_link_options(transcriber_jni PRIVATE -static-openmp)
endfunction()
cmake_language(DEFER DIRECTORY "${CMAKE_SOURCE_DIR}" CALL lt_add_jni_target)
