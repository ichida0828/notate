# Notate（リポジトリ ichida0828/notate）の作業ルール

授業や会議の録音を、Android 端末の中だけで文字起こし・要約するアプリ（Notate）。音声認識は Cohere Transcribe 2 Nano を端末上で動かす。概要は `README.md`、使い方は `docs/usage.md`、セットアップ・ビルド・テストは `docs/development.md`。

- ユーザーへの返答・報告・コード内コメント・コミットメッセージは日本語。
- git の作者は設定を変えず、コマンドごとに指定する: `git -c user.name=ichida0828 -c user.email=354779577+ichida0828@users.noreply.github.com commit ...`（GitHub がメールを隠すために用意したアドレス。プロフィールの活動グラフに数えられる）。コミットメッセージの最後に、作業した AI を実際のモデル名で `Co-Authored-By:` に書く（Claude の例: `Co-Authored-By: Claude <使ったモデル名> <noreply@anthropic.com>`）。どの AI で作業してもこの形にする。
- push はユーザーが頼んだときだけ。作業ごとにブランチを切り、`main` に直接コミット・push しない。作業用ブランチへのコミットは確認なしで進めてよい。
- Gradle は `JAVA_HOME=$HOME/.jdks/jbr-21.0.11`（JDK 21）で実行する。Android Studio 同梱の Java 25 では動かない。
- `third_party/` 以下（CrispASR とそのサブモジュール）のソースは変更しない。ネイティブ側の設定は `app/src/main/cpp/transcriber.cmake` に書く。
- `local.properties`・署名鍵・`*.gguf`・`build/`・`.cxx/` はコミットしない。
