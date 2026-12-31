"""Small, local, consented pilot sets. Fail on possible cross-split overlap."""
import json,re,hashlib
from pathlib import Path
from difflib import SequenceMatcher
import numpy as np
import soundfile as sf
from benchmark import normalize,evaluate

def require(ok,msg):
    if not ok: raise ValueError(msg)

def fingerprint(x):
    active=np.flatnonzero(abs(x)>.03*abs(x).max())
    require(len(active)>100,'silent')
    x=x[active[0]:active[-1]+1]
    envelope=np.array([np.sqrt(np.mean(b*b)) for b in np.array_split(x,96)])
    return envelope/(np.linalg.norm(envelope)+1e-12)

def validate(file):
    file=Path(file).resolve()
    seen=set()
    rows=[]
    checks=[]
    for line in file.read_text(encoding='utf-8-sig').splitlines():
        r=json.loads(line)
        for k in ('speaker','id','group','text','wav'):
            require(isinstance(r[k],str) and r[k].strip(),'missing '+k)
        require(r['consent'] is True and r['fresh'] is True and r['native_review'] is True,'rights/review')
        require(r['id'] not in seen,'duplicate id')
        seen.add(r['id'])
        require(r['split'] in ('train','holdout') and r['kind'] in ('mn','mixed'),'category')
        require(re.search('[А-Яа-яӨөҮүЁё]',r['text']),'Mongolian required')
        require(isinstance(r['terms'],list) and isinstance(r['numbers'],list),'annotations')
        require(all(isinstance(t,str) and t.strip() and t in r['text'] for t in r['terms']+r['numbers']),'annotation mismatch')
        require((r['kind']=='mixed')==bool(r['terms'])==bool(re.search('[a-zA-Z]',r['text'])),'English labels')
        require(all(re.search('[a-zA-Z]',t) for t in r['terms']),'English terms')
        require(not re.search(r'\d',r['text']) or r['numbers'],'numbers')
        p=(file.parent/r['wav']).resolve()
        require(p.is_relative_to(file.parent) and p.suffix.lower()=='.wav','local WAV')
        x,sr=sf.read(p,dtype='float32')
        require(x.ndim==1 and sr==16000 and 8000<=len(x)<=240000 and np.isfinite(x).all(),'mono 16 kHz, 0.5–15 s')
        h=hashlib.sha256(x.tobytes()).hexdigest()
        sig=fingerprint(x)
        txt=normalize(r['text']).replace(' ','')
        for old,other,prev,key in checks:
            require(h!=key,'duplicate audio')
            if old['split']==r['split']: continue
            for k in ('speaker','group'):
                require(old[k].casefold().strip()!=r[k].casefold().strip(),'overlap '+k)
            require(SequenceMatcher(None,txt,prev,autojunk=False).ratio()<.90,'near text')
            require(np.dot(sig,other)<.985,'near audio')
        checks.append((r,sig,txt,h))
        r['path']=p
        rows.append(r)
    for split in ['train','holdout']:
        for kind in ['mn','mixed']:
            require(any(r['split']==split and r['kind']==kind for r in rows),'missing stratum')
    require(any(r['numbers'] and r['split']=='holdout' for r in rows),'no holdout numbers')
    return rows

def hits(pred,items):
    return sum(bool(re.search(r'(?<!\w)'+re.escape(t)+r'(?!\w)',pred)) for t in items)

def paired(rows,decode,out):
    result={}
    with (out/'pairs.jsonl').open('w',encoding='utf8') as f:
        for kind in ('mn','mixed'):
            subset=[r for r in rows if r['split']=='holdout' and r['kind']==kind]
            for engine in ('base','adapter'):
                pairs=[]
                for r in subset:
                    pred=decode(r,engine=='adapter')
                    pairs.append(dict(attempted='1',engine=engine,reference=r['text'],prediction=pred))
                    print(json.dumps(dict(id=r['id'],kind=kind,engine=engine,prediction=pred),ensure_ascii=False),file=f)
                score=evaluate(pairs)[engine]
                for field in ('terms','numbers'):
                    score[field]=dict(exact=sum(hits(p['prediction'],r[field]) for p,r in zip(pairs,subset)),total=sum(len(r[field]) for r in subset))
                result[kind+'_'+engine]=score
    return result
