# Notate（リポジトリ ichida0828/notate）の作業ルール

授業や会議の録音を、Android 端末の中だけで文字起こし・要約するアプリ（Notate）。音声認識は Cohere Transcribe 2 Nano を端末上で動かす。詳しい手順は `README.md`。

- ユーザーへの返答・報告・コード内コメント・コミットメッセージは日本語。
- git の作者は設定を変えず、コマンドごとに指定する: `git -c user.name=Claude -c user.email=noreply@anthropic.com commit ...`
- push はユーザーが頼んだときだけ。コミットもユーザーが確認してから。
- Gradle は `JAVA_HOME=$HOME/.jdks/jbr-21.0.11`（JDK 21）で実行する。Android Studio 同梱の Java 25 では動かない。
- `third_party/` 以下（CrispASR とそのサブモジュール）のソースは変更しない。ネイティブ側の設定は `app/src/main/cpp/transcriber.cmake` に書く。
- `local.properties`・署名鍵・`*.gguf`・`build/`・`.cxx/` はコミットしない。
