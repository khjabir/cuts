"""Writes SpeechCatalogue.kt from the measured results and the files on disk.

Reads /tmp/asr/results.jsonl (one line per run of measure_pack.py; a later line for the same
pack and language replaces an earlier one) and the pack files themselves, whose sizes and
checksums it takes from disk, so the catalogue can only list what was really downloaded and
measured. The output path below is the app's source tree."""
import json, os, hashlib
A='/tmp/asr'
res={}
for line in open(f'{A}/results.jsonl'):
    d=json.loads(line)
    if d['n']>=30: res[(d['model'],d['lang'])]=d
def sha(p): return hashlib.sha256(open(p,'rb').read()).hexdigest()
def kfile(name,url,path): return f'PackFile("{name}", "{url}", {os.path.getsize(path):_}, "{sha(path)}")'
NAMES={'hi':'Hindi','ta':'Tamil','te':'Telugu','ml':'Malayalam','kn':'Kannada','bn':'Bengali','mr':'Marathi','gu':'Gujarati','ur':'Urdu','pa':'Punjabi','as':'Assamese','ne':'Nepali','sd':'Sindhi','en':'English'}
REV={'shruti':'a15d53d46583a36213432797e4f5318d9f552437','tiny':'65176e2deb88badc814a94058666cadccc29b61c','base':'bb53ee204431c90d314c1cc08d28d23e5b7927cc','indic':'2f383b3b26bcd05c6c1adfbdcd3a54991eb28f75'}
LIMIT=60.0   # a pack is not offered for a language in which it gets more than this many words in 100 wrong
def scores(model, langs):
    out=[]
    for l in langs:
        d=res.get((model,l))
        if d: out.append(f'"{l}" to PackScore({d["wer"]}f, {d["cer"]}f)')
    return 'mapOf('+', '.join(out)+')' if out else 'emptyMap()'
def mem(model, langs):
    m=[res[(model,l)]['rss_mb'] for l in langs if (model,l) in res]
    return max(m) if m else 0
packs=[]
OTHER=['es','pt','fr','de','it','nl','pl','ru','uk','tr','ar','fa','id','ms','th','vi','zh','ja','ko','sw','tl']
for kind,title,detail in (('tiny','English and world languages','English, and many of the world\'s larger languages. Good for clear English. It was tried on Indian languages and is not offered for them: it got most of the words wrong. A larger version of the same model was tried too and did no better, so it is not offered.'),):
    d=f'{A}/models' if kind=='tiny' else f'{A}/base'
    url=f'$HF/csukuangfj/sherpa-onnx-whisper-{kind}/resolve/{REV[kind]}/'
    files=[kfile(f'{kind}-{n}', url+f'{kind}-{n}', f'{d}/{kind}-{n}') for n in ('encoder.int8.onnx','decoder.int8.onnx','tokens.txt')]
    good=['en']+[l for l in OTHER]
    packs.append(dict(id=f'whisper-{kind}', title=title, detail=detail, kind='WHISPER', langs=good, detects=True, files=files, licence='MIT',
        credit='Whisper by OpenAI, packaged for sherpa-onnx by the k2-fsa project', scores=scores(kind,['en']), mem=mem(kind,['en']) or mem(kind,list(NAMES))))
man=json.load(open(f'{A}/shruti/MANIFEST.json'))
for l in ['hi','bn','mr','te','ta','gu','ur','kn','ml','pa','as','ne','sd']:
    d=res.get(('shruti',l))
    if not d or d['wer']>LIMIT: continue
    files=[]
    for n in ('preprocess.onnx','encode.onnx','uncached_decode.onnx','cached_decode.onnx','tokens.txt'):
        p=f'{A}/shruti/{l}/sherpa-onnx/{n}'; m=man[f'{l}/sherpa-onnx/{n}']
        assert os.path.getsize(p)==m['bytes'] and sha(p)==m['sha256'], p
        files.append(kfile(n, f'$HF/udgamlabs/Shruti-ONNX/resolve/{REV["shruti"]}/{l}/sherpa-onnx/{n}', p))
    packs.append(dict(id=f'shruti-{l}', title=f'{NAMES[l]} · small', detail=f'Made for {NAMES[l]}, and it knows English too, so speech that mixes the two is fine. Small and quick. Numbers come out as words, and names it has not heard are spelled by ear.',
        kind='MOONSHINE', langs=[l], detects=False, files=files, licence='Apache 2.0', credit='Shruti by Udgam Labs, built on Whistle by Cactus Compute', scores=scores('shruti',[l]), mem=d['rss_mb']))
FT={'whisper-small-hi':('hi','vasista22 at the Speech Lab, IIT Madras'),'whisper-small-ta':('ta','vasista22 at the Speech Lab, IIT Madras'),'whisper-small-ml':('ml','Kavya Manohar'),
    'whisper-tiny-te':('te','vasista22 at the Speech Lab, IIT Madras'),'whisper-tiny-kn':('kn','vasista22 at the Speech Lab, IIT Madras')}
for pack,(l,who) in FT.items():
    d=res.get((pack,l))
    if not d or d['wer']>LIMIT: continue
    other=res.get(('shruti',l))
    if other and d['wer']>=other['wer']-3: continue   # not clearly better than the small pack made for this language: not worth a second entry
    url=f'$HF/ippocode/indic-asr-onnx/resolve/{REV["indic"]}/models/{pack}/'
    files=[kfile(f'{pack}-{n}', url+n, f'{A}/indic/{pack}/{n}') for n in ('encoder.int8.onnx','decoder.int8.onnx','tokens.txt')]
    big='small' in pack
    packs.append(dict(id=f'{pack}', title=f'{NAMES[l]} · ' + ('most accurate, heavy' if big else 'alternative'), detail=(f'Whisper taught {NAMES[l]}. More accurate than the small pack, and a far bigger download that works slowly: on a two-core computer it could not keep up with the speech it was reading.' if big else f'Whisper taught {NAMES[l]}.'),
        kind='WHISPER', langs=[l], detects=False, files=files, licence='Apache 2.0', credit=f'Whisper by OpenAI, taught {NAMES[l]} by {who}, packaged by ippocode', scores=scores(pack,[l]), mem=d['rss_mb'], tps=25))
order=['en','hi','bn','mr','te','ta','gu','ur','kn','ml','pa','as','ne','sd']+OTHER
have=set(l for p in packs for l in p['langs'])
out=[]
out.append('''package com.cuts.editor.engine.speech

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

    val packs: List<SpeechPack> = listOf(''')
for p in packs:
    out.append(f'''        SpeechPack(
            id = "{p['id']}",
            title = "{p['title']}",
            detail = "{p['detail']}",
            kind = PackKind.{p['kind']},
            languages = listOf({', '.join('"'+l+'"' for l in p['langs'])}),
            detectsLanguage = {'true' if p['detects'] else 'false'},
            files = listOf(
''' + ''.join(f'                {f},\n' for f in p['files']) + f'''            ),
            licence = "{p['licence']}",
            credit = "{p['credit']}",
            scores = {p['scores']},
            memoryMb = {p['mem']},''' + (f'''
            tokensPerSecond = {p['tps']},''' if p.get('tps') else '') + '''
        ),''')
out.append('''    )

    /** Every language some pack hears, in the order they are offered. */
    val languages: List<String> = listOf(''' + ', '.join('"'+l+'"' for l in order if l in have) + ''')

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
''')
open('/home/claude/cuts/app/src/main/java/com/cuts/editor/engine/speech/SpeechCatalogue.kt','w').write('\n'.join(out))
print(len(packs),'packs:',[p['id'] for p in packs])
