"""Word and character error rates of one speech model on the first N test recordings of one language.

    python3 tools/speech/measure_pack.py <model> <language code> <how many recordings>

It expects, under /tmp/asr and /tmp/fleurs, the pack files and the FLEURS test recordings laid out
as the functions below read them (docs/SPEECH_PACKS.md says where each comes from), and the
sherpa-onnx, soundfile and numpy Python packages. It prints one line of JSON.


Audio goes through the same steps as in the app: the voice detector cuts it into pieces of at
most eight seconds, and each piece is read on its own."""
import sys, os, time, json, unicodedata, resource
import numpy as np, soundfile as sf, sherpa_onnx
kind, lang, n = sys.argv[1], sys.argv[2], int(sys.argv[3])
A='/tmp/asr'
def make():
    if kind in ('tiny','base'):
        d = f'{A}/models' if kind=='tiny' else f'{A}/base'
        return sherpa_onnx.OfflineRecognizer.from_whisper(encoder=f'{d}/{kind}-encoder.int8.onnx', decoder=f'{d}/{kind}-decoder.int8.onnx', tokens=f'{d}/{kind}-tokens.txt', language=lang, task='transcribe', num_threads=2)
    if kind.startswith('whisper-'):
        d=f'{A}/indic/{kind}'
        return sherpa_onnx.OfflineRecognizer.from_whisper(encoder=f'{d}/encoder.int8.onnx', decoder=f'{d}/decoder.int8.onnx', tokens=f'{d}/tokens.txt', language=lang, task='transcribe', num_threads=2)
    if kind=='dolphin':
        return sherpa_onnx.OfflineRecognizer.from_dolphin_ctc(model=f'{A}/dolphin/model.int8.onnx', tokens=f'{A}/dolphin/tokens.txt', num_threads=2)
    if kind=='shruti':
        d=f'{A}/shruti/{lang}/sherpa-onnx'
        return sherpa_onnx.OfflineRecognizer.from_moonshine(preprocessor=f'{d}/preprocess.onnx', encoder=f'{d}/encode.onnx', uncached_decoder=f'{d}/uncached_decode.onnx', cached_decoder=f'{d}/cached_decode.onnx', tokens=f'{d}/tokens.txt', num_threads=2)
    raise SystemExit('unknown model')
def vad():
    c=sherpa_onnx.VadModelConfig()
    c.silero_vad.model=f'{A}/models/silero_vad.onnx'; c.silero_vad.threshold=0.5
    c.silero_vad.min_silence_duration=0.3; c.silero_vad.min_speech_duration=0.2; c.silero_vad.max_speech_duration=8
    c.silero_vad.window_size=512; c.sample_rate=16000
    return sherpa_onnx.VoiceActivityDetector(c, buffer_size_in_seconds=60)
def pieces(a):
    v=vad(); out=[]
    for i in range(0, len(a)-511, 512):
        v.accept_waveform(a[i:i+512])
        while not v.empty(): out.append(np.array(v.front.samples)); v.pop()
    v.flush()
    while not v.empty(): out.append(np.array(v.front.samples)); v.pop()
    return out
def collapse(t):
    """A stuck model says the same word or phrase over and over. As in the app: at most two in a row."""
    out=[]
    for w in t.split():
        out.append(w)
        for size in (1,2,3):
            n=len(out)
            if n>=3*size and out[n-size:]==out[n-2*size:n-size]==out[n-3*size:n-2*size]:
                del out[n-size:]; break
    return ' '.join(out)
def norm(s):
    s=unicodedata.normalize('NFKC', s).lower().replace('\u200d','').replace('\u200c','')
    s=''.join(' ' if unicodedata.category(c)[0] in 'PS' else c for c in s)
    return ' '.join(s.split())
def dist(a,b):
    prev=list(range(len(b)+1))
    for i,x in enumerate(a,1):
        cur=[i]+[0]*len(b)
        for j,y in enumerate(b,1): cur[j]=min(prev[j]+1, cur[j-1]+1, prev[j-1]+(x!=y))
        prev=cur
    return prev[-1]
refs={}
for line in open(f'/tmp/fleurs/{lang}/test.tsv', encoding='utf-8'):
    p=line.rstrip('\n').split('\t')
    if len(p)>3: refs[p[1]]=p[3] if p[3].strip() else p[2]
files=sorted(f for f in os.listdir(f'/tmp/fleurs/{lang}') if f.endswith('.wav') and f in refs)[:n]
r=make(); we=wn=ce=cn=0; audio=0.0; t0=time.time(); samples=[]
for f in files:
    a,sr=sf.read(f'/tmp/fleurs/{lang}/{f}', dtype='float32')
    if a.ndim>1: a=a.mean(axis=1)
    assert sr==16000, sr
    audio+=len(a)/sr; text=[]
    for seg in pieces(a):
        s=r.create_stream()
        # Whisper spells Indian scripts with several tokens a letter; the engine's default of six
        # tokens a second of sound cuts such text short. The app sets the same value, for the
        # packs taught an Indian language only: for the general packs it only lets a stuck model
        # repeat itself for longer.
        if kind.startswith('whisper-'): s.set_option('max_tokens_per_second','25')
        s.accept_waveform(16000, seg); r.decode_stream(s); text.append(collapse(s.result.text.strip()))
    hyp=norm(' '.join(text)); ref=norm(refs[f])
    we+=dist(ref.split(), hyp.split()); wn+=len(ref.split())
    ce+=dist(ref.replace(' ',''), hyp.replace(' ','')); cn+=len(ref.replace(' ',''))
    if len(samples)<2: samples.append((ref[:90], hyp[:90]))
took=time.time()-t0
out=dict(model=kind, lang=lang, n=len(files), wer=round(100*we/max(wn,1),1), cer=round(100*ce/max(cn,1),1), speed=round(audio/took,1), audio_s=round(audio), rss_mb=resource.getrusage(resource.RUSAGE_SELF).ru_maxrss//1024, samples=samples)
print(json.dumps(out, ensure_ascii=False))
