import functools
import re
import threading
from pathlib import Path

import ctranslate2
import numpy as np
import sentencepiece
from faster_whisper import WhisperModel

BASE = Path(__file__).resolve().parent
languages = {"English": "en", "Tiếng Việt": "vi", "日本語": "ja", "中文": "zh"}
lock = threading.Lock()


@functools.lru_cache(None)
def speech():
    return WhisperModel(
        str(BASE / "small"),
        device="cpu",
        compute_type="int8",
        cpu_threads=6,
        local_files_only=True,
    )


@functools.lru_cache(None)
def pair(src, dst):
    name = src + "_" + dst
    path = BASE / name if "ja" in name else BASE / ("translate-" + name + "-1_9")
    return (
        sentencepiece.SentencePieceProcessor(
            model_file=str(path / "sentencepiece.model")
        ),
        ctranslate2.Translator(
            str(path / "model"), compute_type="int8", intra_threads=4
        ),
    )


def translate(text, src, dst):
    if not text or dst in ("off", src):
        return text
    if "en" not in (src, dst):
        return translate(translate(text, src, "en"), "en", dst)
    sentences = re.split(r"(?<=[.!?])\s+|(?<=[。！？])(?=.)", text)
    if len(sentences) > 1:
        return " ".join(translate(s, src, dst) for s in sentences)
    sp, model = pair(src, dst)
    tokens = model.translate_batch(
        [sp.encode(text, out_type=str)], beam_size=2, max_decoding_length=180
    )[0].hypotheses[0]
    return "".join(tokens).replace("▁", " ").strip()


def caption(data, src, dst, context=0):
    a = np.frombuffer(data, dtype="<i2").astype("float32") / 32768
    window = a
    a = window[context // 2 :]
    text = ""
    with lock:
        if len(a) >= 6400 and np.max(np.abs(a)) > 0.006:
            if src == "auto":
                _, _, scores = speech().detect_language(audio=window)
                src = max(
                    (p, lang) for lang, p in scores if lang in languages.values()
                )[1]
            segments, _ = speech().transcribe(
                a,
                language=src,
                beam_size=1,
                temperature=0,
                condition_on_previous_text=False,
                vad_filter=True,
                vad_parameters=dict(min_silence_duration_ms=350),
                max_new_tokens=110,
            )
            text = "".join(s.text for s in segments if s.no_speech_prob < 0.8).strip()
        return dict(
            language=src if text else None,
            text=text,
            translation=translate(text, src, dst) if dst not in (src, "off") else "",
        )
