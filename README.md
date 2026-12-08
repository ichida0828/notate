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
   - 「録音開始」→「停止」: 16kHz モノラルで録音（長時間録音。詳しくは下の「長時間録音と長い録音の文字起こし」）。録音は `files/recordings/<日時>/audio.wav` に保存され、一覧から選んで文字起こしできます。
   - 「ファイルを選ぶ」: wav / mp3 / m4a など。16kHz モノラルに変換します。
3. 言語（日本語 / 英語 / 自動）とスレッド数（既定は min(4, コア数)）を選び、「文字起こし」を押す。
4. 結果（`[mm:ss] テキスト`）と測定値が出ます。「結果と測定値をコピー」でまとめてコピーできます。
5. 測定は 1 回 1 行（タブ区切り）で `files/bench.log` にも追記されます。PC に回収:

   ```bash
   adb pull /sdcard/Android/data/app.lecturetranscriber/files/bench.log
   ```

   列: 日時, 端末, ABI, バックエンド, 言語, スレッド, 音声秒, 読み込み秒, 文字起こし秒, 実時間比, VmHWM(kB), VmRSS(kB), セグメント数, ビルド(バージョン/命令セット), CPU 情報

セッションは一度開いたら使い回すので、2 回目以降の読み込み時間は 0 と表示されます（スレッド数を変えたときは開き直します）。

## 長時間録音と長い録音の文字起こし

90 分の授業を録音して、そのまま文字起こしするための機能です。

### 録音
- 「録音開始」で録音サービス（フォアグラウンドサービス）が始まります。画面を消しても、他のアプリを開いても録音は続きます。録音中は通知バーに経過時間が出て、「停止」「★ ブックマーク」を押せます（通知をタップするとアプリに戻ります）。
- 初回はマイクと通知の許可を聞かれます。**通知を拒否しても録音はできます**（通知バーに出ないだけです）。
- 録音の開始は、アプリを前面に開いているときだけです（Android 14 以降の制約）。
- 保存場所: `files/recordings/<yyyyMMdd-HHmmss>/` の中。
  - `audio.wav`: 16kHz モノラル PCM16 の音声（1 回の録音 = 1 ファイル）
  - `session.json`: 開始時刻、状態（recording / finished）、長さ、ブックマークの秒数、文字起こしの進捗
  - `transcript.txt`: 文字起こし結果（`[hh:mm:ss] 本文`）。文字起こしを始めると作られます
- 録音中は画面に経過時間とブックマーク数が出ます（画面を作り直しても、サービス側が持っているので表示は戻ります）。
- 画面を消している間も CPU が止まらないよう、録音中だけ PARTIAL_WAKE_LOCK を取ります（6 時間で自動解除）。
- 空き容量: 開始時に 500MB 未満だと警告を出します。録音中に 100MB を切ると、自動で停止して保存します（画面に理由が出ます）。
- 容量の目安: 16kHz モノラル PCM16 で **1 時間 約 115MB**（90 分で約 170MB）。

### 落ちたときの復元
- 10 秒ごとに WAV ヘッダーのサイズ欄を書き直して fsync します。アプリが落ちたり端末が再起動したりしても、最大でも直前の数秒しか失いません。
- 次にアプリを開いたとき、`session.json` が recording のまま残っている録音を見つけて、ファイルサイズから WAV ヘッダーを直し、finished にします。画面に「中断された録音を復元しました」と出ます。ブックマークは 10 秒ごとと押した時点で保存されるので残ります。

### 録音一覧
- 画面の「録音一覧」に、日時・長さ・ブックマーク数・文字起こしの状態（未 / 途中 / 済み）が出ます。選ぶとその録音が文字起こしの対象になります。削除機能はありません（不要なものは `files/recordings/` から手で消してください）。
- 「ファイルを選ぶ」は従来どおりで、ファイル全体をメモリに読み込みます（長い音声には向きません）。
- 旧版の `files/recordings/rec_*.wav` は一覧には出ません。

### 長い録音の文字起こし
- 録音を選んで「文字起こし」を押すと、WAV をストリームで読み、**約 5 分のブロック**ごとにモデルへ渡します。90 分の音声でも、メモリに載るのは 1 ブロック分（約 19MB）だけです。
- 境目は、5 分付近の前後 5 秒の中で最も静かな 100ms の窓の中央で切ります（単語の途中で切らないため）。各セグメントの時刻にはブロックの開始時刻が足されます。
- ブロックが終わるたびに `transcript.txt` へ追記して fsync し、`session.json` の進捗を更新します。画面にも結果が足されていきます。進捗（何分まで済んだか / 全体、何倍速か）も出ます。処理中は画面が消えません。
- **再開**: 途中でアプリが落ちても、同じ録音を選んで「文字起こし（続きから）」を押すと、済んだブロックの次から再開します（`transcript.txt` は進捗に合わせて切り詰めるので、重複しません）。最後まで済んだ録音をもう一度押すと、最初からやり直します。
- 文字起こしは画面を開いたまま行う前提です（バックグラウンドで続けるサービスはありません）。録音中は文字起こしを始められません。

### 未対応・制限
- 通話や他のアプリの音声フォーカスの奪取などで録音が無音になる場合の検出・対処は未対応です（その間の音声は無音のまま記録されます）。
- 文字起こしはバックグラウンド実行に未対応です（アプリを閉じると止まります。続きから再開はできます）。
- 録音の削除・名前変更・再生はありません。
- WAV は 4GB（16kHz なら約 37 時間）が上限で、ウェイクロックは 6 時間で切れます。それより長い録音は想定していません。
- ブロックの境目でモデルが文脈を失うため、境目の前後の文のつながりは不完全になることがあります。

## テスト

```bash
export JAVA_HOME=$HOME/.jdks/jbr-21.0.11
./gradlew testDebugUnitTest
```

リサンプリング、PCM16 と float の変換、WAV ヘッダの書き出し・解析・修復、ブロック分割（静かな点の探索）、時刻のずらしと行の整形、session.json の読み書きと中断された録音の復元、/proc/cpuinfo の解析と互換判定、SHA-256 とサイズの検証のユニットテスト（JVM）です。ダウンロード本体（通信）のテストはありません。ネイティブ部分の動作確認は実機・エミュレーターで行います。

## ライセンス

- CrispASR: MIT
- Cohere Transcribe 2 Nano のモデル: Apache 2.0
