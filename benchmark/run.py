import csv, hashlib, io, json, statistics, sys, tarfile
from pathlib import Path
from time import perf_counter as clock
from benchmark import evaluate, normalize

def clips(root):
    samples=json.loads(Path('fleurs-pilot.json').read_text())['samples']
    ids=[s['id'] for s in samples]
    with (root/'test.tsv').open(encoding='utf8',newline='') as f:
        refs={r[1]:r[2] for r in csv.reader(f,delimiter='\t') if len(r)>=3}
    data={}
    with tarfile.open(root/'test.tar.gz','r|gz') as tar:
        for m in tar:
            name=Path(m.name).name
            if m.isfile() and name in ids:
                data[name]=tar.extractfile(m).read()
                if len(data)==len(ids): break
    manifest=[dict(id=i,sha256=hashlib.sha256(data[i]).hexdigest(),duration_ms=s['duration_ms']) for i,s in zip(ids,samples)]
    file=Path('manifest.json')
    if file.exists(): assert json.loads(file.read_text())==manifest
    else: file.write_text(json.dumps(manifest,indent=2))
    assert sum(len(normalize(refs[i]).replace(' ','')) for i in ids)==1437
    assert sum(len(normalize(refs[i]).split()) for i in ids)==233
    return [(m,refs[m['id']],data[m['id']]) for m in manifest]

def run(engine,root):
    inputs=clips(root)
    if engine=='check': return
    import soundfile as sf
    if engine=='buzz':
        import torch
        from transformers import WhisperProcessor,WhisperForConditionalGeneration,GenerationConfig
        torch.set_num_threads(4)
        start=clock()
        p=WhisperProcessor.from_pretrained(root/'buzz')
        cfg=GenerationConfig.from_pretrained(root/'buzz')
        proc=clock()-start
        model=WhisperForConditionalGeneration.from_pretrained(root/'buzz',dtype=torch.float16).eval()
        @torch.inference_mode()
        def decode(x):
            f=p(x,sampling_rate=16000,return_tensors='pt',return_attention_mask=True)
            tokens=model.generate(f.input_features.half(),attention_mask=f.attention_mask,generation_config=cfg)
            return p.batch_decode(tokens,skip_special_tokens=True)[0].strip()
    else:
        assert engine=='base'
        from faster_whisper import WhisperModel
        start=clock()
        proc=None
        model=WhisperModel(str(root/'base'),device='cpu',compute_type='int8',cpu_threads=4)
        def decode(x):
            segs,_=model.transcribe(x,language='mn',task='transcribe',beam_size=3,vad_filter=True,condition_on_previous_text=False)
            return ' '.join(s.text.strip() for s in segs).strip()
    stats=dict(engine=engine,device='cpu',threads=4,processor_config_s=proc,total_load_s=clock()-start)
    print(stats,flush=True)
    rows=[]
    for m,ref,b in inputs:
        start=clock()
        pred=err=''
        try:
            x,sr=sf.read(io.BytesIO(b),dtype='float32')
            assert sr==16000 and x.ndim==1 and round(len(x)/16)==m['duration_ms']
            pred=decode(x)
        except Exception as e:
            err=repr(e)
        elapsed=clock()-start
        row=dict(engine=engine,id=m['id'],duration_ms=m['duration_ms'],attempted='1',reference=ref,prediction=pred,error=err,e2e_s=elapsed)
        metric=evaluate([row])[engine]
        row.update({k:metric[k] for k in ('char_errors','chars','word_errors','words','cer','wer','no_output')})
        rows.append(row)
        print(row['id'],elapsed,pred,err,metric['cer'],metric['wer'],flush=True)
        with open(engine+'.csv','w',newline='',encoding='utf8') as f:
            writer=csv.DictWriter(f,fieldnames=row.keys())
            writer.writeheader()
            writer.writerows(rows)
        stats.update(metrics=evaluate(rows)[engine],failures=sum(bool(r['error']) for r in rows),median_s=statistics.median(r['e2e_s'] for r in rows))
        Path(engine+'.json').write_text(json.dumps(stats,indent=2))
        if len(rows)==1 and (err or not normalize(pred)): raise RuntimeError('Smoke check failed')
    print(stats)
if __name__=='__main__': run(sys.argv[1],Path(sys.argv[2]).resolve())
