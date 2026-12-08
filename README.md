# 講義文字起こし（試作）

Cohere Transcribe 2 Nano（音声認識モデル、GGUF 形式 Q8_0、約 504MB）が Android 端末上で実用的な速さで動くかを測るための試作アプリです。
[CrispASR](https://github.com/CrispStrobe/CrispASR)（C++ 製の音声認識ライブラリ）を NDK でビルドし、JNI 経由で Kotlin から呼びます。

測るもの: モデル読み込み時間、文字起こし時間、実時間比（音声秒 ÷ 処理秒）、ピークメモリ（VmHWM）、使われたバックエンド名。

## セットアップ

1. サブモジュールを取得する。

   ```bash
   git submodule update --init --depth 1 third_party/CrispASR
   cd third_party/CrispASR
   git submodule update --init --depth 1 ggml third_party/c2pa-audio
   ```

   `third_party/c2pa-audio` は音声認識には使いませんが、ヘッダ（`sha256.h`）が一部のバックエンドのビルドに必要です。
2. Android SDK（`%LOCALAPPDATA%\Android\Sdk`）に次を入れる。
   - NDK `30.0.16248370`
   - CMake `3.31.6`
   - Platform `android-35`
3. `local.properties` に `sdk.dir=...` を書く（Android Studio が作ります。git 管理外）。
4. JDK 21 を使う。例: `export JAVA_HOME=$HOME/.jdks/jbr-21.0.11`（Android Studio 同梱の Java 25 では動きません）。

## ビルド

```bash
export JAVA_HOME=$HOME/.jdks/jbr-21.0.11
./gradlew assembleDebug
# 出力: app/build/outputs/apk/debug/app-debug.apk
```

- 初回は CrispASR 全体をコンパイルするため時間がかかります（数分〜十数分）。
- 対象 ABI は `arm64-v8a`（実機）と `x86_64`（エミュレーター）。debug ビルドでも native は Release（-O3）です。
- arm64 は既定で `armv8.2-a+dotprod+i8mm` を使います（ggml の行列演算が速くなる）。i8mm 非対応の端末向けには `-PggmlArmArch=armv8.2-a+dotprod` でビルドします。命令セットは `versionName` の末尾（`-i8mm` / `-dotprod`）と画面の「ビルド」行で見分けられます。
- 対象 ABI は `-PabiFilters=arm64-v8a`（カンマ区切り）で切り替えられます。既定は `arm64-v8a,x86_64`。
- `ggmlArmArch` を変えてビルドするときは、ネイティブのキャッシュが混ざらないよう `app/.cxx` を消してから行ってください。
- 実機用 APK 2 種類の作り方（出力は `dist/`、git 管理外）:

  ```bash
  rm -rf app/.cxx && ./gradlew assembleDebug -PggmlArmArch=armv8.2-a+dotprod+i8mm -PabiFilters=arm64-v8a
  cp app/build/outputs/apk/debug/app-debug.apk dist/lecture-transcriber-0.1.0-i8mm.apk
  rm -rf app/.cxx && ./gradlew assembleDebug -PggmlArmArch=armv8.2-a+dotprod -PabiFilters=arm64-v8a
  cp app/build/outputs/apk/debug/app-debug.apk dist/lecture-transcriber-0.1.0-dotprod.apk
  ```

## スマホだけで試す手順（PC と USB でつなげないとき）

1. APK を Google ドライブなどでスマホに送り、スマホ上で開いてインストールする（「提供元不明のアプリ」の許可が要ります）。
2. どちらの APK を入れるか:
   - `-i8mm` 版（速い）: Snapdragon 8 Gen 1 以降、Tensor G3 以降など、i8mm 対応の SoC。
   - `-dotprod` 版（互換）: それ以外の多くの arm64 端末。迷ったらこちら。
   - i8mm 版を非対応の端末に入れても、アプリが落ちる前に「この端末は i8mm に非対応です。dotprod 版の APK を入れてください」と表示され、文字起こしボタンが無効になります。画面の「CPU」行で dotprod / i8mm の有無が分かります。
3. **Wi-Fi につないで**アプリを開き、「モデルをダウンロード（504MB）」を押す。進捗が MB と % で出ます。ダウンロード中・文字起こし中は画面が消えません。途中で切れたら、もう一度押すと続きから再開します。完了するとサイズと SHA-256 を確認し、一致したときだけモデルとして使われます（不一致ならエラーを出して破棄）。
4. 録音するか「ファイルを選ぶ」で音声を用意し、「文字起こし」を押す。結果は「結果と測定値をコピー」でコピーできます。画面を作り直したあとは「前回の結果を表示」で最新の結果を見られます。
5. 測定値は `bench.log` にも追記されます（PC があれば `adb pull`）。スマホだけなら、コピーした結果をそのまま共有してください。
- CrispASR の CMake はプロジェクトの最上位で使う前提のため、Gradle の cmake パスを `third_party/CrispASR/CMakeLists.txt` に向け、JNI ライブラリは `app/src/main/cpp/transcriber.cmake`（`CMAKE_PROJECT_TOP_LEVEL_INCLUDES` で読み込み）から足しています。

## モデルの入手と配置

[cstr/cohere-transcribe-2.0-nano-GGUF](https://huggingface.co/cstr/cohere-transcribe-2.0-nano-GGUF) から Q8_0 の GGUF を入手し、`cohere-transcribe-2-nano-q8_0.gguf` という名前で次の場所に置きます。

```bash
adb shell mkdir -p /sdcard/Android/data/app.lecturetranscriber/files/models
adb push cohere-transcribe-2-nano-q8_0.gguf /sdcard/Android/data/app.lecturetranscriber/files/models/
```

（一度アプリを起動してからのほうが、フォルダの権限の都合でうまくいきます。）アプリの「モデルを取り込む」ボタンから、端末内の .gguf を選んでコピーすることもできます。

## 使い方

1. アプリを起動し、画面上部にモデルの有無とサイズが出ることを確認する。
2. 音声を用意する。
   - 「録音開始」→「録音停止」: 16kHz モノラルで録音。録音は `files/recordings/rec_*.wav` に保存され、あとで「ファイルを選ぶ」から同じ音声で再測定できます。
   - 「ファイルを選ぶ」: wav / mp3 / m4a など。16kHz モノラルに変換します。
3. 言語（日本語 / 英語 / 自動）とスレッド数（既定は min(4, コア数)）を選び、「文字起こし」を押す。
4. 結果（`[mm:ss] テキスト`）と測定値が出ます。「結果と測定値をコピー」でまとめてコピーできます。
5. 測定は 1 回 1 行（タブ区切り）で `files/bench.log` にも追記されます。PC に回収:

   ```bash
   adb pull /sdcard/Android/data/app.lecturetranscriber/files/bench.log
   ```

   列: 日時, 端末, ABI, バックエンド, 言語, スレッド, 音声秒, 読み込み秒, 文字起こし秒, 実時間比, VmHWM(kB), VmRSS(kB), セグメント数, ビルド(バージョン/命令セット), CPU 情報

セッションは一度開いたら使い回すので、2 回目以降の読み込み時間は 0 と表示されます（スレッド数を変えたときは開き直します）。

## テスト

```bash
export JAVA_HOME=$HOME/.jdks/jbr-21.0.11
./gradlew testDebugUnitTest
```

リサンプリング、PCM16 と float の変換、WAV ヘッダの書き出し、/proc/cpuinfo の解析と互換判定、SHA-256 とサイズの検証のユニットテスト（JVM）です。ダウンロード本体（通信）のテストはありません。ネイティブ部分の動作確認は実機・エミュレーターで行います。

## ライセンス

- CrispASR: MIT
- Cohere Transcribe 2 Nano のモデル: Apache 2.0
