# Other people's work in Cuts

Cuts is built on these. Thank you to their authors.

## Inside the app

| What | Used for | Licence | Source |
|---|---|---|---|
| AndroidX, Jetpack Compose, Media3 | The app's screens, playback and export | Apache 2.0 | https://developer.android.com/jetpack/androidx |
| Kotlin, kotlinx.coroutines, kotlinx.serialization | Language and libraries | Apache 2.0 | https://github.com/JetBrains/kotlin |
| sherpa-onnx 2.0.4 | Runs the voice detector and the speech models | Apache 2.0 | https://github.com/k2-fsa/sherpa-onnx |
| ONNX Runtime (inside sherpa-onnx) | Runs the models' arithmetic | MIT | https://github.com/microsoft/onnxruntime |
| Silero VAD | Finds where someone is speaking (Cut pauses, and the first step of captions) | MIT | https://github.com/snakers4/silero-vad |
| Baloo 2, Baloo Thambi 2, Baloo Tammudu 2, Baloo Chettan 2, Baloo Tamma 2, Baloo Da 2, Baloo Bhai 2, Baloo Paaji 2 | The Rounded and Chunky fonts | SIL Open Font License 1.1 | https://github.com/EkType/Baloo2 |
| Anton | The Poster font | SIL Open Font License 1.1 | https://github.com/googlefonts/AntonFont |

Font copyright lines, as their licence asks:

- Copyright 2019 The Baloo 2 Project Authors (https://github.com/EkType/Baloo2)
- Copyright 2020 The Anton Project Authors (https://github.com/googlefonts/AntonFont.git)

The full text of the Open Font License is in [docs/licences/OFL-1.1.txt](docs/licences/OFL-1.1.txt).
The fonts are used unmodified. The sherpa-onnx library is not stored in this repository: the
build downloads its published release file and checks it against a fixed checksum
(see `app/build.gradle.kts`).

## Downloaded by the app when you ask for it

Language packs are not part of the app. Each is fetched from its packager's own hosting when
you choose it, and stays under its own licence.

| Pack | Model | Licence | Fetched from |
|---|---|---|---|
| English and world languages | Whisper tiny by OpenAI, converted for sherpa-onnx by the k2-fsa project | MIT | huggingface.co/csukuangfj/sherpa-onnx-whisper-tiny |
| One per Indian language, small | Shruti by Udgam Labs, a modified version of Whistle by Cactus Compute | Apache 2.0 | huggingface.co/udgamlabs/Shruti-ONNX |
| Hindi and Tamil, most accurate | Whisper small by OpenAI, taught Hindi and Tamil by vasista22 (Speech Lab, IIT Madras), converted by ippocode | Apache 2.0 | huggingface.co/ippocode/indic-asr-onnx |

The Shruti repository asks that its NOTICE be kept with the model. It begins: "Shruti.
Copyright 2026 Udgam Labs. This product is a modified version of Cactus Whistle
(https://huggingface.co/Cactus-Compute/whistle), copyright Cactus Compute, licensed under the
Apache License, Version 2.0." The full notice, with the list of speech collections the models
were trained on, is in that repository.

## Used only to test the app

| What | Licence | Source |
|---|---|---|
| The two spoken sentences in `app/src/androidTest/assets/talk.mp4`, from the LibriSpeech corpus (Panayotov, Chen, Povey and Khudanpur), joined with a pause between them and set over a test pattern | CC BY 4.0 | https://www.openslr.org/12 |
| The Hindi sentence in `app/src/androidTest/assets/hindi.mp4`, the opening of one recording from the FLEURS test set (Google), set over a test pattern. FLEURS recordings were also what the language packs were measured on | CC BY 4.0 | https://huggingface.co/datasets/google/fleurs |
