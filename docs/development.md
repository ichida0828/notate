# 開発者向け: セットアップ・ビルド・テスト

アプリの概要は [README](../README.md)、使い方と機能の詳しい説明は [usage.md](usage.md) にあります。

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
  cp app/build/outputs/apk/debug/app-debug.apk dist/notate-0.1.0-i8mm.apk
  rm -rf app/.cxx && ./gradlew assembleDebug -PggmlArmArch=armv8.2-a+dotprod -PabiFilters=arm64-v8a
  cp app/build/outputs/apk/debug/app-debug.apk dist/notate-0.1.0-dotprod.apk
  ```

## スマホだけで試す手順（PC と USB でつなげないとき）

1. APK を Google ドライブなどでスマホに送り、スマホ上で開いてインストールする（「提供元不明のアプリ」の許可が要ります）。
2. どちらの APK を入れるか:
   - `-i8mm` 版（速い）: Snapdragon 8 Gen 1 以降、Tensor G3 以降など、i8mm 対応の SoC。
   - `-dotprod` 版（互換）: それ以外の多くの arm64 端末。迷ったらこちら。
   - i8mm 版を非対応の端末に入れても、アプリが落ちる前に「この端末は i8mm に非対応です。dotprod 版の APK を入れてください」と表示され、文字起こしボタンが無効になります。画面の「CPU」行で dotprod / i8mm の有無が分かります。
3. **Wi-Fi につないで**アプリを開き、ホーム右上の「︙」→「設定」→「モデルの管理」で、文字起こしの「ダウンロード」（504MB）を押す。進捗が MB と % で出ます。ダウンロード中・文字起こし中は画面が消えません。途中で切れたら、もう一度押すと続きから再開します。完了するとサイズと SHA-256 を確認し、一致したときだけモデルとして使われます（不一致ならエラーを出して破棄）。
4. 録音するか「音声ファイルを取り込む」で音声を用意し、録音を開いて「文字起こし」を押す（[usage.md](usage.md) の「使い方」を参照）。
- CrispASR の CMake はプロジェクトの最上位で使う前提のため、Gradle の cmake パスを `third_party/CrispASR/CMakeLists.txt` に向け、JNI ライブラリは `app/src/main/cpp/transcriber.cmake`（`CMAKE_PROJECT_TOP_LEVEL_INCLUDES` で読み込み）から足しています。

## モデルの入手と配置

[cstr/cohere-transcribe-2.0-nano-GGUF](https://huggingface.co/cstr/cohere-transcribe-2.0-nano-GGUF) から Q8_0 の GGUF を入手し、`cohere-transcribe-2-nano-q8_0.gguf` という名前で次の場所に置きます。

```bash
adb shell mkdir -p /sdcard/Android/data/app.lecturetranscriber/files/models
adb push cohere-transcribe-2-nano-q8_0.gguf /sdcard/Android/data/app.lecturetranscriber/files/models/
```

（一度アプリを起動してからのほうが、フォルダの権限の都合でうまくいきます。）アプリの設定画面の「モデルを取り込む」ボタンから、端末内の .gguf を選んでコピーすることもできます。

## テスト

```bash
export JAVA_HOME=$HOME/.jdks/jbr-21.0.11
./gradlew testDebugUnitTest
```

title / course（古い session.json の kind は読み飛ばす）、話者の区切り・割り当て・グループ番号の扱い・speakers.json、無音区間の検出と silence.json、最近の科目、検索、録音中のブロック分割（40 秒で 20〜40 秒の静かな所）、録音中の WAV の読み取り、写真の記録と並び、書き出しの Markdown/テキスト、録音の取り込み・削除・科目一覧、リサンプリング、PCM16 と float の変換、WAV ヘッダの書き出し・解析・修復、ブロック分割（静かな点の探索）、時刻のずらしと行の整形、文への分割（単語あり・なし）、本文の読み取り（`[hh:mm:ss]` 行・ブックマークの差し込み）、session.json の読み書きと中断された録音の復元、/proc/cpuinfo の解析と互換判定、SHA-256 とサイズの検証、思考出力の除去、用語集の置き換え・保存、Markdown の読み取り、要約の指示文・部分への分割・文脈長の選び方のユニットテスト（JVM）です。ダウンロード本体（通信）のテストはありません。ネイティブ部分の動作確認は実機・エミュレーターで行います。
