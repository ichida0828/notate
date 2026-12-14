# Notate

授業や会議を録音して、**Android 端末の中だけで**文字起こし・要約・質問ができるアプリです。音声も文字も外部のサーバーに送りません（通信はモデルのダウンロードだけ）。

<!-- 画面のスクリーンショットをここに入れる -->

## 主な機能

- 90 分の授業でも録れる長時間録音（画面を消しても続き、アプリが落ちても数秒分しか失わない）
- 録音しながらの文字起こしと、1 文ごとの時刻つき本文（行を押すとその位置から再生）
- 端末内の言語モデルによる要約・質問・用語集（答えに根拠の時刻が付く）
- 話者の区別、板書写真の時刻つき挿入、検索、Markdown・ZIP への書き出し

## 技術構成

- **アプリ**: Kotlin・Jetpack Compose。録音と重い処理はフォアグラウンドサービスと WorkManager で画面から切り離して動かす
- **音声認識**: C++ 製の [CrispASR](https://github.com/CrispStrobe/CrispASR) を NDK でビルドし、JNI 経由で呼ぶ。モデルは Cohere Transcribe 2 Nano（GGUF、約 504MB）
- **要約・質問**: 端末内で動く言語モデル（Qwen3.5-4B、軽量版は LFM2.5-1.2B-JP）
- **話者の区別**: pyannote segmentation 3.0 ＋ TitaNet-Large

## 工夫した点

- 長い録音は約 5 分ずつ、無音の所で区切って文字起こしする。90 分でもメモリに載るのは 1 区切り分（約 19MB）だけで、途中で落ちても続きから再開できる
- モデルが返す数分単位の結果を、単語ごとの時刻から 1 文ずつに分け直し、聞き直しやすくした
- 端末の CPU（i8mm 命令の有無）に合わせた 2 種類のビルドを用意し、非対応の端末では落ちる前に案内を出す

## ドキュメント

- [使い方と機能の詳細](docs/usage.md)
- [セットアップ・ビルド・テスト](docs/development.md)
- [デザインの方針](docs/design-plan.md)

## ライセンス

- このリポジトリのコード: MIT（`LICENSE`）
- CrispASR: MIT
- 話者の区別モデル: pyannote segmentation 3.0 は MIT、NVIDIA TitaNet-Large は CC-BY-4.0（上の表を参照）
- Cohere Transcribe 2 Nano のモデル: Apache 2.0

