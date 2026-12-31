package com.cuts.editor.engine.speech

/**
 * The language packs the app knows how to fetch.
 *
 * Every entry here was downloaded, checked against the checksum listed, and run on recordings
 * before it was added; the scores are what it got wrong on forty test recordings in that
 * language (docs/SPEECH_PACKS.md says how). A pack is not offered for a language in which it got
 * more than sixty words in a hundred wrong. Addresses name an exact revision of each file, and
 * the download is refused if what arrives does not match the checksum.
 *
 * This file is written by tools/speech/make_catalogue.py from the measurements. Change that, not this.
 */
object SpeechCatalogue {

    private const val HF = "https://huggingface.co"

    val packs: List<SpeechPack> = listOf(
        SpeechPack(
            id = "whisper-tiny",
            title = "English and world languages",
            detail = "English, and many of the world's larger languages. Good for clear English. It was tried on Indian languages and is not offered for them: it got most of the words wrong. A larger version of the same model was tried too and did no better, so it is not offered.",
            kind = PackKind.WHISPER,
            languages = listOf("en", "es", "pt", "fr", "de", "it", "nl", "pl", "ru", "uk", "tr", "ar", "fa", "id", "ms", "th", "vi", "zh", "ja", "ko", "sw", "tl"),
            detectsLanguage = true,
            files = listOf(
                PackFile("tiny-encoder.int8.onnx", "$HF/csukuangfj/sherpa-onnx-whisper-tiny/resolve/65176e2deb88badc814a94058666cadccc29b61c/tiny-encoder.int8.onnx", 12_937_772, "d24fb083ae3b1041fc24e97971d60e280c9342201fbb67b0ab428a8b4a51a434"),
                PackFile("tiny-decoder.int8.onnx", "$HF/csukuangfj/sherpa-onnx-whisper-tiny/resolve/65176e2deb88badc814a94058666cadccc29b61c/tiny-decoder.int8.onnx", 89_855_401, "d2fece8dd42771f1df975c6c0445770d0c292bf7547c2cae04a6c0cc57540925"),
                PackFile("tiny-tokens.txt", "$HF/csukuangfj/sherpa-onnx-whisper-tiny/resolve/65176e2deb88badc814a94058666cadccc29b61c/tiny-tokens.txt", 816_730, "b34b360dbb493e781e479794586d661700670d65564001f23024971d1f2fa126"),
            ),
            licence = "MIT",
            credit = "Whisper by OpenAI, packaged for sherpa-onnx by the k2-fsa project",
            scores = mapOf("en" to PackScore(22.6f, 14.1f)),
            memoryMb = 343,
        ),
        SpeechPack(
            id = "shruti-hi",
            title = "Hindi · small",
            detail = "Made for Hindi, and it knows English too, so speech that mixes the two is fine. Small and quick. Numbers come out as words, and names it has not heard are spelled by ear.",
            kind = PackKind.MOONSHINE,
            languages = listOf("hi"),
            detectsLanguage = false,
            files = listOf(
                PackFile("preprocess.onnx", "$HF/udgamlabs/Shruti-ONNX/resolve/a15d53d46583a36213432797e4f5318d9f552437/hi/sherpa-onnx/preprocess.onnx", 912_310, "859b1bac985a6c0a9bff5b0ee520779e5ed14adbdcbe9188c664d3e918fb2203"),
                PackFile("encode.onnx", "$HF/udgamlabs/Shruti-ONNX/resolve/a15d53d46583a36213432797e4f5318d9f552437/hi/sherpa-onnx/encode.onnx", 19_637_087, "7ea1ff910d43a70463bc1938cc8dc75438df851787de9bd0ada84c9d6e427754"),
                PackFile("uncached_decode.onnx", "$HF/udgamlabs/Shruti-ONNX/resolve/a15d53d46583a36213432797e4f5318d9f552437/hi/sherpa-onnx/uncached_decode.onnx", 418_654, "e28312e760ac79dad7e28046ba4dabfb9b1adb6d8b01bef8059bd9c71b5242be"),
                PackFile("cached_decode.onnx", "$HF/udgamlabs/Shruti-ONNX/resolve/a15d53d46583a36213432797e4f5318d9f552437/hi/sherpa-onnx/cached_decode.onnx", 32_241_067, "5bf4a6cd95a15bea7506f1bc6c159a42c4ef9a8ed3fc1239e66ee19de4e1b0b3"),
                PackFile("tokens.txt", "$HF/udgamlabs/Shruti-ONNX/resolve/a15d53d46583a36213432797e4f5318d9f552437/hi/sherpa-onnx/tokens.txt", 110_114, "7dde32df5c450b1cc7440bd614625d9ba57aaedcb9c6d4dc0e3fedbca2f116c8"),
            ),
            licence = "Apache 2.0",
            credit = "Shruti by Udgam Labs, built on Whistle by Cactus Compute",
            scores = mapOf("hi" to PackScore(25.0f, 20.0f)),
            memoryMb = 282,
        ),
        SpeechPack(
            id = "shruti-bn",
            title = "Bengali · small",
            detail = "Made for Bengali, and it knows English too, so speech that mixes the two is fine. Small and quick. Numbers come out as words, and names it has not heard are spelled by ear.",
            kind = PackKind.MOONSHINE,
            languages = listOf("bn"),
            detectsLanguage = false,
            files = listOf(
                PackFile("preprocess.onnx", "$HF/udgamlabs/Shruti-ONNX/resolve/a15d53d46583a36213432797e4f5318d9f552437/bn/sherpa-onnx/preprocess.onnx", 912_310, "859b1bac985a6c0a9bff5b0ee520779e5ed14adbdcbe9188c664d3e918fb2203"),
                PackFile("encode.onnx", "$HF/udgamlabs/Shruti-ONNX/resolve/a15d53d46583a36213432797e4f5318d9f552437/bn/sherpa-onnx/encode.onnx", 19_637_087, "dc451f40803254e0fcb9b34ed283815fe9a2227e9ef829b1c2670a3a51e7ba5a"),
                PackFile("uncached_decode.onnx", "$HF/udgamlabs/Shruti-ONNX/resolve/a15d53d46583a36213432797e4f5318d9f552437/bn/sherpa-onnx/uncached_decode.onnx", 421_454, "bb50aaeffa579692be00448ec51ba24b73589864fe7e2c42cf3f1c6cf991b510"),
                PackFile("cached_decode.onnx", "$HF/udgamlabs/Shruti-ONNX/resolve/a15d53d46583a36213432797e4f5318d9f552437/bn/sherpa-onnx/cached_decode.onnx", 32_801_767, "d049b91287aeead337275060724e429969bf8035de7e0c5ad783b9537e87df70"),
                PackFile("tokens.txt", "$HF/udgamlabs/Shruti-ONNX/resolve/a15d53d46583a36213432797e4f5318d9f552437/bn/sherpa-onnx/tokens.txt", 120_578, "5cf9207d7d1a3e2c8fff6eb319b7578b811f586b72935991ae9db555824d7738"),
            ),
            licence = "Apache 2.0",
            credit = "Shruti by Udgam Labs, built on Whistle by Cactus Compute",
            scores = mapOf("bn" to PackScore(32.4f, 17.3f)),
            memoryMb = 318,
        ),
        SpeechPack(
            id = "shruti-mr",
            title = "Marathi · small",
            detail = "Made for Marathi, and it knows English too, so speech that mixes the two is fine. Small and quick. Numbers come out as words, and names it has not heard are spelled by ear.",
            kind = PackKind.MOONSHINE,
            languages = listOf("mr"),
            detectsLanguage = false,
            files = listOf(
                PackFile("preprocess.onnx", "$HF/udgamlabs/Shruti-ONNX/resolve/a15d53d46583a36213432797e4f5318d9f552437/mr/sherpa-onnx/preprocess.onnx", 912_310, "859b1bac985a6c0a9bff5b0ee520779e5ed14adbdcbe9188c664d3e918fb2203"),
                PackFile("encode.onnx", "$HF/udgamlabs/Shruti-ONNX/resolve/a15d53d46583a36213432797e4f5318d9f552437/mr/sherpa-onnx/encode.onnx", 19_637_087, "179edda289cdd4838618d5facde07263176d05faa5c62ea71db1e24840200386"),
                PackFile("uncached_decode.onnx", "$HF/udgamlabs/Shruti-ONNX/resolve/a15d53d46583a36213432797e4f5318d9f552437/mr/sherpa-onnx/uncached_decode.onnx", 420_254, "82cb00111e05332580eb344d9b499c9cf7f273cba9b9cc101e2c0d95b1914f03"),
                PackFile("cached_decode.onnx", "$HF/udgamlabs/Shruti-ONNX/resolve/a15d53d46583a36213432797e4f5318d9f552437/mr/sherpa-onnx/cached_decode.onnx", 32_561_467, "d28128a7eea3dd6f55974149cfbd128cd7e720177600ea23312c1601132de2de"),
                PackFile("tokens.txt", "$HF/udgamlabs/Shruti-ONNX/resolve/a15d53d46583a36213432797e4f5318d9f552437/mr/sherpa-onnx/tokens.txt", 117_032, "a4ecd77c4958512cc100caa290e0767df8bea818e711b7cca4474de22db583a7"),
            ),
            licence = "Apache 2.0",
            credit = "Shruti by Udgam Labs, built on Whistle by Cactus Compute",
            scores = mapOf("mr" to PackScore(36.5f, 15.4f)),
            memoryMb = 365,
        ),
        SpeechPack(
            id = "shruti-te",
            title = "Telugu · small",
            detail = "Made for Telugu, and it knows English too, so speech that mixes the two is fine. Small and quick. Numbers come out as words, and names it has not heard are spelled by ear.",
            kind = PackKind.MOONSHINE,
            languages = listOf("te"),
            detectsLanguage = false,
            files = listOf(
                PackFile("preprocess.onnx", "$HF/udgamlabs/Shruti-ONNX/resolve/a15d53d46583a36213432797e4f5318d9f552437/te/sherpa-onnx/preprocess.onnx", 912_310, "859b1bac985a6c0a9bff5b0ee520779e5ed14adbdcbe9188c664d3e918fb2203"),
                PackFile("encode.onnx", "$HF/udgamlabs/Shruti-ONNX/resolve/a15d53d46583a36213432797e4f5318d9f552437/te/sherpa-onnx/encode.onnx", 19_637_087, "2bd36f1170a42b0a842c81a1e8118811b166488a686223d0a195b57e7fb71642"),
                PackFile("uncached_decode.onnx", "$HF/udgamlabs/Shruti-ONNX/resolve/a15d53d46583a36213432797e4f5318d9f552437/te/sherpa-onnx/uncached_decode.onnx", 421_454, "bb50aaeffa579692be00448ec51ba24b73589864fe7e2c42cf3f1c6cf991b510"),
                PackFile("cached_decode.onnx", "$HF/udgamlabs/Shruti-ONNX/resolve/a15d53d46583a36213432797e4f5318d9f552437/te/sherpa-onnx/cached_decode.onnx", 32_801_767, "695e071dc484120457cec7cabf6d78addafe7b7d63ba64301af3a278c3744701"),
                PackFile("tokens.txt", "$HF/udgamlabs/Shruti-ONNX/resolve/a15d53d46583a36213432797e4f5318d9f552437/te/sherpa-onnx/tokens.txt", 120_752, "aead59cb98514cdc031c51ca0ed3dd2375e85fe81c05844bdbbf4f4b20505e32"),
            ),
            licence = "Apache 2.0",
            credit = "Shruti by Udgam Labs, built on Whistle by Cactus Compute",
            scores = mapOf("te" to PackScore(37.4f, 17.4f)),
            memoryMb = 305,
        ),
        SpeechPack(
            id = "shruti-ta",
            title = "Tamil · small",
            detail = "Made for Tamil, and it knows English too, so speech that mixes the two is fine. Small and quick. Numbers come out as words, and names it has not heard are spelled by ear.",
            kind = PackKind.MOONSHINE,
            languages = listOf("ta"),
            detectsLanguage = false,
            files = listOf(
                PackFile("preprocess.onnx", "$HF/udgamlabs/Shruti-ONNX/resolve/a15d53d46583a36213432797e4f5318d9f552437/ta/sherpa-onnx/preprocess.onnx", 912_310, "859b1bac985a6c0a9bff5b0ee520779e5ed14adbdcbe9188c664d3e918fb2203"),
                PackFile("encode.onnx", "$HF/udgamlabs/Shruti-ONNX/resolve/a15d53d46583a36213432797e4f5318d9f552437/ta/sherpa-onnx/encode.onnx", 19_637_087, "2c3f3fbb837292a7cc5889ae21f89b95f6b2bc9a9047935eabfa8a796c2ce01f"),
                PackFile("uncached_decode.onnx", "$HF/udgamlabs/Shruti-ONNX/resolve/a15d53d46583a36213432797e4f5318d9f552437/ta/sherpa-onnx/uncached_decode.onnx", 421_454, "bb50aaeffa579692be00448ec51ba24b73589864fe7e2c42cf3f1c6cf991b510"),
                PackFile("cached_decode.onnx", "$HF/udgamlabs/Shruti-ONNX/resolve/a15d53d46583a36213432797e4f5318d9f552437/ta/sherpa-onnx/cached_decode.onnx", 32_801_767, "c82febe2c16763540866ce20dfc5e73e59b2eeee8aad8cad0c109aad1f7d09a3"),
                PackFile("tokens.txt", "$HF/udgamlabs/Shruti-ONNX/resolve/a15d53d46583a36213432797e4f5318d9f552437/ta/sherpa-onnx/tokens.txt", 121_454, "2fed263e159fd4bda1553336545f2cc38042ee9b8ff6fb90f20afefee6900fa1"),
            ),
            licence = "Apache 2.0",
            credit = "Shruti by Udgam Labs, built on Whistle by Cactus Compute",
            scores = mapOf("ta" to PackScore(44.9f, 18.9f)),
            memoryMb = 327,
        ),
        SpeechPack(
            id = "shruti-gu",
            title = "Gujarati · small",
            detail = "Made for Gujarati, and it knows English too, so speech that mixes the two is fine. Small and quick. Numbers come out as words, and names it has not heard are spelled by ear.",
            kind = PackKind.MOONSHINE,
            languages = listOf("gu"),
            detectsLanguage = false,
            files = listOf(
                PackFile("preprocess.onnx", "$HF/udgamlabs/Shruti-ONNX/resolve/a15d53d46583a36213432797e4f5318d9f552437/gu/sherpa-onnx/preprocess.onnx", 912_310, "859b1bac985a6c0a9bff5b0ee520779e5ed14adbdcbe9188c664d3e918fb2203"),
                PackFile("encode.onnx", "$HF/udgamlabs/Shruti-ONNX/resolve/a15d53d46583a36213432797e4f5318d9f552437/gu/sherpa-onnx/encode.onnx", 19_637_087, "6316ef8a3bae0aa7edb5cfd06595d7d7615da1162f62a10d254ee4c9d00c004a"),
                PackFile("uncached_decode.onnx", "$HF/udgamlabs/Shruti-ONNX/resolve/a15d53d46583a36213432797e4f5318d9f552437/gu/sherpa-onnx/uncached_decode.onnx", 421_454, "bb50aaeffa579692be00448ec51ba24b73589864fe7e2c42cf3f1c6cf991b510"),
                PackFile("cached_decode.onnx", "$HF/udgamlabs/Shruti-ONNX/resolve/a15d53d46583a36213432797e4f5318d9f552437/gu/sherpa-onnx/cached_decode.onnx", 32_801_767, "633218648ef48becead66029ca5d840dca4dc3f04a906a7094a4da41a7247817"),
                PackFile("tokens.txt", "$HF/udgamlabs/Shruti-ONNX/resolve/a15d53d46583a36213432797e4f5318d9f552437/gu/sherpa-onnx/tokens.txt", 120_164, "28cba5bf919581329b6760e2d261d4a9970ba558e4655c1870d1bbc11954c9e8"),
            ),
            licence = "Apache 2.0",
            credit = "Shruti by Udgam Labs, built on Whistle by Cactus Compute",
            scores = mapOf("gu" to PackScore(31.7f, 18.9f)),
            memoryMb = 311,
        ),
        SpeechPack(
            id = "shruti-ur",
            title = "Urdu · small",
            detail = "Made for Urdu, and it knows English too, so speech that mixes the two is fine. Small and quick. Numbers come out as words, and names it has not heard are spelled by ear.",
            kind = PackKind.MOONSHINE,
            languages = listOf("ur"),
            detectsLanguage = false,
            files = listOf(
                PackFile("preprocess.onnx", "$HF/udgamlabs/Shruti-ONNX/resolve/a15d53d46583a36213432797e4f5318d9f552437/ur/sherpa-onnx/preprocess.onnx", 912_310, "859b1bac985a6c0a9bff5b0ee520779e5ed14adbdcbe9188c664d3e918fb2203"),
                PackFile("encode.onnx", "$HF/udgamlabs/Shruti-ONNX/resolve/a15d53d46583a36213432797e4f5318d9f552437/ur/sherpa-onnx/encode.onnx", 19_637_087, "2e9954cbe5eb84efa2c0a492fd630848d4052d75032e23515ec2243d9c5ad736"),
                PackFile("uncached_decode.onnx", "$HF/udgamlabs/Shruti-ONNX/resolve/a15d53d46583a36213432797e4f5318d9f552437/ur/sherpa-onnx/uncached_decode.onnx", 421_454, "bb50aaeffa579692be00448ec51ba24b73589864fe7e2c42cf3f1c6cf991b510"),
                PackFile("cached_decode.onnx", "$HF/udgamlabs/Shruti-ONNX/resolve/a15d53d46583a36213432797e4f5318d9f552437/ur/sherpa-onnx/cached_decode.onnx", 32_801_767, "112b8f6c848e842d7f1bb4435d8810ab6e08303911946c53c8b9da15afccb3bc"),
                PackFile("tokens.txt", "$HF/udgamlabs/Shruti-ONNX/resolve/a15d53d46583a36213432797e4f5318d9f552437/ur/sherpa-onnx/tokens.txt", 118_676, "59613996b916de8b84eb0fa0c90b0b4956c2a1bc75a8d648719ecd7438c99b86"),
            ),
            licence = "Apache 2.0",
            credit = "Shruti by Udgam Labs, built on Whistle by Cactus Compute",
            scores = mapOf("ur" to PackScore(30.4f, 21.5f)),
            memoryMb = 299,
        ),
        SpeechPack(
            id = "shruti-kn",
            title = "Kannada · small",
            detail = "Made for Kannada, and it knows English too, so speech that mixes the two is fine. Small and quick. Numbers come out as words, and names it has not heard are spelled by ear.",
            kind = PackKind.MOONSHINE,
            languages = listOf("kn"),
            detectsLanguage = false,
            files = listOf(
                PackFile("preprocess.onnx", "$HF/udgamlabs/Shruti-ONNX/resolve/a15d53d46583a36213432797e4f5318d9f552437/kn/sherpa-onnx/preprocess.onnx", 912_310, "859b1bac985a6c0a9bff5b0ee520779e5ed14adbdcbe9188c664d3e918fb2203"),
                PackFile("encode.onnx", "$HF/udgamlabs/Shruti-ONNX/resolve/a15d53d46583a36213432797e4f5318d9f552437/kn/sherpa-onnx/encode.onnx", 19_637_087, "4be8e5843618d0a796b9ea5525953987aa236e2a7a71bfd9d8975e4b27f95530"),
                PackFile("uncached_decode.onnx", "$HF/udgamlabs/Shruti-ONNX/resolve/a15d53d46583a36213432797e4f5318d9f552437/kn/sherpa-onnx/uncached_decode.onnx", 421_454, "bb50aaeffa579692be00448ec51ba24b73589864fe7e2c42cf3f1c6cf991b510"),
                PackFile("cached_decode.onnx", "$HF/udgamlabs/Shruti-ONNX/resolve/a15d53d46583a36213432797e4f5318d9f552437/kn/sherpa-onnx/cached_decode.onnx", 32_801_767, "d49dc270241b62633b6d0d61c4499d5de3daf91cb3051283df5f3bca4cc88022"),
                PackFile("tokens.txt", "$HF/udgamlabs/Shruti-ONNX/resolve/a15d53d46583a36213432797e4f5318d9f552437/kn/sherpa-onnx/tokens.txt", 120_566, "4d9c05146181d93227fcad8b32badb055f6085945aaec080088ac6709fedcaf5"),
            ),
            licence = "Apache 2.0",
            credit = "Shruti by Udgam Labs, built on Whistle by Cactus Compute",
            scores = mapOf("kn" to PackScore(46.9f, 30.6f)),
            memoryMb = 310,
        ),
        SpeechPack(
            id = "shruti-ml",
            title = "Malayalam · small",
            detail = "Made for Malayalam, and it knows English too, so speech that mixes the two is fine. Small and quick. Numbers come out as words, and names it has not heard are spelled by ear.",
            kind = PackKind.MOONSHINE,
            languages = listOf("ml"),
            detectsLanguage = false,
            files = listOf(
                PackFile("preprocess.onnx", "$HF/udgamlabs/Shruti-ONNX/resolve/a15d53d46583a36213432797e4f5318d9f552437/ml/sherpa-onnx/preprocess.onnx", 912_310, "859b1bac985a6c0a9bff5b0ee520779e5ed14adbdcbe9188c664d3e918fb2203"),
                PackFile("encode.onnx", "$HF/udgamlabs/Shruti-ONNX/resolve/a15d53d46583a36213432797e4f5318d9f552437/ml/sherpa-onnx/encode.onnx", 19_637_087, "39aae36fb9fc4bccd0246db192d4a3cc057b525cb88a8d94057c8ffb6e12a91c"),
                PackFile("uncached_decode.onnx", "$HF/udgamlabs/Shruti-ONNX/resolve/a15d53d46583a36213432797e4f5318d9f552437/ml/sherpa-onnx/uncached_decode.onnx", 421_454, "bb50aaeffa579692be00448ec51ba24b73589864fe7e2c42cf3f1c6cf991b510"),
                PackFile("cached_decode.onnx", "$HF/udgamlabs/Shruti-ONNX/resolve/a15d53d46583a36213432797e4f5318d9f552437/ml/sherpa-onnx/cached_decode.onnx", 32_801_767, "8c7dfe229cc4ec5e5d15414b98fa99c3f6082976d47d68d814d21b74ddf7eadd"),
                PackFile("tokens.txt", "$HF/udgamlabs/Shruti-ONNX/resolve/a15d53d46583a36213432797e4f5318d9f552437/ml/sherpa-onnx/tokens.txt", 121_184, "2a0b9674e6f57fe3371e120de8c0eef47b5b0e7e02b8db2cdae8f2ddc9e89559"),
            ),
            licence = "Apache 2.0",
            credit = "Shruti by Udgam Labs, built on Whistle by Cactus Compute",
            scores = mapOf("ml" to PackScore(39.2f, 15.9f)),
            memoryMb = 349,
        ),
        SpeechPack(
            id = "shruti-pa",
            title = "Punjabi · small",
            detail = "Made for Punjabi, and it knows English too, so speech that mixes the two is fine. Small and quick. Numbers come out as words, and names it has not heard are spelled by ear.",
            kind = PackKind.MOONSHINE,
            languages = listOf("pa"),
            detectsLanguage = false,
            files = listOf(
                PackFile("preprocess.onnx", "$HF/udgamlabs/Shruti-ONNX/resolve/a15d53d46583a36213432797e4f5318d9f552437/pa/sherpa-onnx/preprocess.onnx", 912_310, "859b1bac985a6c0a9bff5b0ee520779e5ed14adbdcbe9188c664d3e918fb2203"),
                PackFile("encode.onnx", "$HF/udgamlabs/Shruti-ONNX/resolve/a15d53d46583a36213432797e4f5318d9f552437/pa/sherpa-onnx/encode.onnx", 19_637_087, "7ef7cb7ce7b01a3557a9928970ae6430c60ee501fd63ad9953c985769edb4752"),
                PackFile("uncached_decode.onnx", "$HF/udgamlabs/Shruti-ONNX/resolve/a15d53d46583a36213432797e4f5318d9f552437/pa/sherpa-onnx/uncached_decode.onnx", 421_454, "bb50aaeffa579692be00448ec51ba24b73589864fe7e2c42cf3f1c6cf991b510"),
                PackFile("cached_decode.onnx", "$HF/udgamlabs/Shruti-ONNX/resolve/a15d53d46583a36213432797e4f5318d9f552437/pa/sherpa-onnx/cached_decode.onnx", 32_801_767, "cc4d7e0c1fa434eeda67f42e150ba9741d48435c164554037b46f576001ab941"),
                PackFile("tokens.txt", "$HF/udgamlabs/Shruti-ONNX/resolve/a15d53d46583a36213432797e4f5318d9f552437/pa/sherpa-onnx/tokens.txt", 120_422, "c2a62ba8bf229a8f37ea3ddd40e6c9b0abe804483354bdfe984deab7c2e3a951"),
            ),
            licence = "Apache 2.0",
            credit = "Shruti by Udgam Labs, built on Whistle by Cactus Compute",
            scores = mapOf("pa" to PackScore(32.3f, 22.6f)),
            memoryMb = 304,
        ),
        SpeechPack(
            id = "shruti-as",
            title = "Assamese · small",
            detail = "Made for Assamese, and it knows English too, so speech that mixes the two is fine. Small and quick. Numbers come out as words, and names it has not heard are spelled by ear.",
            kind = PackKind.MOONSHINE,
            languages = listOf("as"),
            detectsLanguage = false,
            files = listOf(
                PackFile("preprocess.onnx", "$HF/udgamlabs/Shruti-ONNX/resolve/a15d53d46583a36213432797e4f5318d9f552437/as/sherpa-onnx/preprocess.onnx", 912_310, "859b1bac985a6c0a9bff5b0ee520779e5ed14adbdcbe9188c664d3e918fb2203"),
                PackFile("encode.onnx", "$HF/udgamlabs/Shruti-ONNX/resolve/a15d53d46583a36213432797e4f5318d9f552437/as/sherpa-onnx/encode.onnx", 19_637_087, "f58a4b721a9f9f9a9ab091439a94a697497e8661ffdc3990b3993cb4f1919a01"),
                PackFile("uncached_decode.onnx", "$HF/udgamlabs/Shruti-ONNX/resolve/a15d53d46583a36213432797e4f5318d9f552437/as/sherpa-onnx/uncached_decode.onnx", 421_454, "bb50aaeffa579692be00448ec51ba24b73589864fe7e2c42cf3f1c6cf991b510"),
                PackFile("cached_decode.onnx", "$HF/udgamlabs/Shruti-ONNX/resolve/a15d53d46583a36213432797e4f5318d9f552437/as/sherpa-onnx/cached_decode.onnx", 32_801_767, "1caff26f3d2aa5e463a579086c5b438fafb4375ff60d03385aeb93affe910678"),
                PackFile("tokens.txt", "$HF/udgamlabs/Shruti-ONNX/resolve/a15d53d46583a36213432797e4f5318d9f552437/as/sherpa-onnx/tokens.txt", 120_560, "99df0ecac0bda668351f1d0346e9931b9769719b5673f675c9772585e72c6a8b"),
            ),
            licence = "Apache 2.0",
            credit = "Shruti by Udgam Labs, built on Whistle by Cactus Compute",
            scores = mapOf("as" to PackScore(38.2f, 18.4f)),
            memoryMb = 296,
        ),
        SpeechPack(
            id = "shruti-ne",
            title = "Nepali · small",
            detail = "Made for Nepali, and it knows English too, so speech that mixes the two is fine. Small and quick. Numbers come out as words, and names it has not heard are spelled by ear.",
            kind = PackKind.MOONSHINE,
            languages = listOf("ne"),
            detectsLanguage = false,
            files = listOf(
                PackFile("preprocess.onnx", "$HF/udgamlabs/Shruti-ONNX/resolve/a15d53d46583a36213432797e4f5318d9f552437/ne/sherpa-onnx/preprocess.onnx", 912_310, "859b1bac985a6c0a9bff5b0ee520779e5ed14adbdcbe9188c664d3e918fb2203"),
                PackFile("encode.onnx", "$HF/udgamlabs/Shruti-ONNX/resolve/a15d53d46583a36213432797e4f5318d9f552437/ne/sherpa-onnx/encode.onnx", 19_637_087, "c2501509d61b71e616b333ba18e8a968cdc95f2bd91c4d5128b889b03c7ad9af"),
                PackFile("uncached_decode.onnx", "$HF/udgamlabs/Shruti-ONNX/resolve/a15d53d46583a36213432797e4f5318d9f552437/ne/sherpa-onnx/uncached_decode.onnx", 420_254, "82cb00111e05332580eb344d9b499c9cf7f273cba9b9cc101e2c0d95b1914f03"),
                PackFile("cached_decode.onnx", "$HF/udgamlabs/Shruti-ONNX/resolve/a15d53d46583a36213432797e4f5318d9f552437/ne/sherpa-onnx/cached_decode.onnx", 32_561_467, "c772c0b0939110bb71937b815a4a0c4c85a3ca7ad2a08f3b5c42890d525d18e5"),
                PackFile("tokens.txt", "$HF/udgamlabs/Shruti-ONNX/resolve/a15d53d46583a36213432797e4f5318d9f552437/ne/sherpa-onnx/tokens.txt", 117_026, "6ac01da188789830a4c96271a90dd35cb1f5e9d93f5f460ad99603e72cc33e3d"),
            ),
            licence = "Apache 2.0",
            credit = "Shruti by Udgam Labs, built on Whistle by Cactus Compute",
            scores = mapOf("ne" to PackScore(44.2f, 20.6f)),
            memoryMb = 308,
        ),
        SpeechPack(
            id = "whisper-small-hi",
            title = "Hindi · most accurate, heavy",
            detail = "Whisper taught Hindi. More accurate than the small pack, and a far bigger download that works slowly: on a two-core computer it could not keep up with the speech it was reading.",
            kind = PackKind.WHISPER,
            languages = listOf("hi"),
            detectsLanguage = false,
            files = listOf(
                PackFile("whisper-small-hi-encoder.int8.onnx", "$HF/ippocode/indic-asr-onnx/resolve/2f383b3b26bcd05c6c1adfbdcd3a54991eb28f75/models/whisper-small-hi/encoder.int8.onnx", 112_413_411, "37a8f9a573a30b8b0c55e0d5cd577096c666a6208529c4026b6c49a55e0dea7b"),
                PackFile("whisper-small-hi-decoder.int8.onnx", "$HF/ippocode/indic-asr-onnx/resolve/2f383b3b26bcd05c6c1adfbdcd3a54991eb28f75/models/whisper-small-hi/decoder.int8.onnx", 262_200_764, "9f2ab915e2b46236f4cc191fe1fb6519c7a75a5c3d4bfe6bce5e8e920e6fd99a"),
                PackFile("whisper-small-hi-tokens.txt", "$HF/ippocode/indic-asr-onnx/resolve/2f383b3b26bcd05c6c1adfbdcd3a54991eb28f75/models/whisper-small-hi/tokens.txt", 816_730, "b34b360dbb493e781e479794586d661700670d65564001f23024971d1f2fa126"),
            ),
            licence = "Apache 2.0",
            credit = "Whisper by OpenAI, taught Hindi by vasista22 at the Speech Lab, IIT Madras, packaged by ippocode",
            scores = mapOf("hi" to PackScore(19.6f, 11.7f)),
            memoryMb = 944,
            tokensPerSecond = 25,
        ),
        SpeechPack(
            id = "whisper-small-ta",
            title = "Tamil · most accurate, heavy",
            detail = "Whisper taught Tamil. More accurate than the small pack, and a far bigger download that works slowly: on a two-core computer it could not keep up with the speech it was reading.",
            kind = PackKind.WHISPER,
            languages = listOf("ta"),
            detectsLanguage = false,
            files = listOf(
                PackFile("whisper-small-ta-encoder.int8.onnx", "$HF/ippocode/indic-asr-onnx/resolve/2f383b3b26bcd05c6c1adfbdcd3a54991eb28f75/models/whisper-small-ta/encoder.int8.onnx", 112_413_411, "c5564b49e9c89d66da59f9a4d4e957be6658c141e766ba72113034123f660b05"),
                PackFile("whisper-small-ta-decoder.int8.onnx", "$HF/ippocode/indic-asr-onnx/resolve/2f383b3b26bcd05c6c1adfbdcd3a54991eb28f75/models/whisper-small-ta/decoder.int8.onnx", 262_200_764, "672e9a3e19b1f150b4e8ba854ed11454b7e6543423ff15e482c0a150c4c2f5e3"),
                PackFile("whisper-small-ta-tokens.txt", "$HF/ippocode/indic-asr-onnx/resolve/2f383b3b26bcd05c6c1adfbdcd3a54991eb28f75/models/whisper-small-ta/tokens.txt", 816_730, "b34b360dbb493e781e479794586d661700670d65564001f23024971d1f2fa126"),
            ),
            licence = "Apache 2.0",
            credit = "Whisper by OpenAI, taught Tamil by vasista22 at the Speech Lab, IIT Madras, packaged by ippocode",
            scores = mapOf("ta" to PackScore(36.1f, 15.3f)),
            memoryMb = 990,
            tokensPerSecond = 25,
        ),
    )

    /** Every language some pack hears, in the order they are offered. */
    val languages: List<String> = listOf("en", "hi", "bn", "mr", "te", "ta", "gu", "ur", "kn", "ml", "pa", "as", "ne", "es", "pt", "fr", "de", "it", "nl", "pl", "ru", "uk", "tr", "ar", "fa", "id", "ms", "th", "vi", "zh", "ja", "ko", "sw", "tl")

    /** Languages in which at least one pack was measured. */
    val measured: Set<String> = packs.flatMap { it.scores.keys }.toSet()

    fun byId(id: String): SpeechPack? = packs.firstOrNull { it.id == id }

    /**
     * The packs worth offering for speech in [language]: those any phone can run first, best
     * measured first among them, then the heavy ones. An empty language means "not sure": the
     * packs that can work it out for themselves.
     */
    fun packsFor(language: String): List<SpeechPack> =
        if (language.isEmpty()) packs.filter { it.detectsLanguage }
        else packs.filter { language in it.languages }.sortedWith(compareBy({ it.heavy }, { it.scores[language]?.words ?: Float.MAX_VALUE }))
}
