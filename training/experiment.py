import argparse,csv,hashlib,io,json,math,random,tarfile,time
from pathlib import Path
import torch
from torch import nn
from safetensors.torch import save_file,load_file
from transformers import WhisperProcessor,WhisperForConditionalGeneration,GenerationConfig
import soundfile as sf
from benchmark import evaluate

def digest(path):
    with path.open('rb') as f: return hashlib.file_digest(f,'sha256').hexdigest()

def public(root):
    for name,h in [('prefix','0aaf2a07b3da39b819984b5d6942ed57f38f60e5b6dff0cb7ecf9795f7f5165b'),('train.tsv','7121d0f3f7b6abf7b682246cdf4e22782cbba05a3d12f50c18dd023eda14af11')]:
        if digest(root/name)!=h: raise ValueError(name)
    name='10009537996232518777.wav'
    with tarfile.open(root/'prefix','r|gz') as t:
        for m in t:
            if m.name=='train/'+name:
                x,sr=sf.read(io.BytesIO(t.extractfile(m).read()),dtype='float32')
                break
    with (root/'train.tsv').open(encoding='utf8') as f:
        text=next(r[2] for r in csv.reader(f,delimiter='\t') if r[1]==name)
    if sr!=16000 or x.ndim!=1: raise ValueError('audio')
    return [dict(id=name,x=x,text=text,split='train')]

class LoRA(nn.Module):
    def __init__(self,layer):
        super().__init__()
        self.base=layer
        self.a=nn.Linear(layer.in_features,4,bias=False,device=layer.weight.device)
        self.b=nn.Linear(4,layer.out_features,bias=False,device=layer.weight.device)
        nn.init.zeros_(self.b.weight)
        self.enabled=True
    def forward(self,x):
        y=self.base(x)
        return y+(2*self.b(self.a(x.float()))).to(y.dtype) if self.enabled else y

def main():
    parser=argparse.ArgumentParser()
    parser.add_argument('mode',choices=['smoke','pilot'])
    parser.add_argument('--root',type=Path,default=Path('cache'))
    parser.add_argument('--out',type=Path,required=True)
    parser.add_argument('--manifest',type=Path)
    parser.add_argument('--device',choices=['cpu','cuda'],default='cuda')
    parser.add_argument('--steps',type=int,default=8)
    args=parser.parse_args()
    start=time.perf_counter()
    torch.manual_seed(4060)
    torch.set_num_threads(4)
    device=args.device
    if device=='cuda':
        if not torch.cuda.is_available(): raise RuntimeError('CUDA required')
        torch.cuda.reset_peak_memory_stats()
    if args.mode=='smoke':
        rows=public(args.root)
        args.steps=1
    else:
        from data import validate
        rows=validate(args.manifest)
        if not 1<=args.steps<=100: raise ValueError('steps 1..100')
    path=args.root/'buzz'
    for k,v in json.loads(Path('model.json').read_text()).items():
        if digest(args.root/k)!=v['sha256']: raise ValueError(k)
    args.out.mkdir(parents=True,exist_ok=False)
    proc=WhisperProcessor.from_pretrained(path,local_files_only=True)
    raw=json.loads((path/"generation_config.json").read_text())
    raw.pop("_from_model_config",None)
    cfg=GenerationConfig(**raw)
    model=WhisperForConditionalGeneration.from_pretrained(path,local_files_only=True,dtype=torch.float16,use_safetensors=True).to(device).eval()
    model.requires_grad_(False)
    modules=[]
    for layer in model.model.decoder.layers[-2:]:
        for att in [layer.self_attn,layer.encoder_attn]:
            for key in ['q_proj','v_proj']:
                mod=LoRA(getattr(att,key))
                setattr(att,key,mod)
                modules.append(mod)
    params={k:p for k,p in model.named_parameters() if p.requires_grad}
    def features(r):
        x=r['x'] if 'x' in r else sf.read(r['path'],dtype='float32')[0]
        f=proc(x,sampling_rate=16000,return_tensors='pt',return_attention_mask=True)
        return dict(input_features=f.input_features.to(device,torch.float16),attention_mask=f.attention_mask.to(device))
    def loss(r):
        ids=proc.tokenizer.encode(r['text'],add_special_tokens=False)
        if not ids or len(ids)>192 or proc.tokenizer.decode(ids).strip()!=r['text'].strip():
            raise ValueError('Check tokenizer round trip or length '+r['id'])
        prompt=[cfg.decoder_start_token_id,cfg.lang_to_id['<|mn|>'],cfg.task_to_id[cfg.task],cfg.no_timestamps_token_id]
        seq=torch.tensor([prompt+ids+[cfg.eos_token_id]],device=device)
        labels=seq[:,1:].clone()
        labels[:,:len(prompt)-1]=-100
        return model(**features(r),decoder_input_ids=seq[:,:-1],labels=labels,use_cache=False).loss.float()
    train=[r for r in rows if r['split']=='train']
    random.Random(4060).shuffle(train)
    initial={k:p.detach().clone() for k,p in params.items()}
    opt=torch.optim.AdamW(params.values(),lr=1e-4,weight_decay=0)
    losses=[]
    for i in range(args.steps):
        opt.zero_grad(set_to_none=True)
        value=loss(train[i%len(train)])
        if not torch.isfinite(value): raise ValueError('loss')
        value.backward()
        norm=nn.utils.clip_grad_norm_(list(params.values()),1,error_if_nonfinite=True)
        opt.step()
        losses.append(float(value.detach()))
        print('step',i+1,'loss',losses[-1],'grad norm',float(norm),flush=True)
    delta=sum(float((initial[k]-p.detach()).square().sum()) for k,p in params.items())**.5
    if not math.isfinite(delta) or delta<=0: raise RuntimeError('no finite update')
    file=args.out/'adapter.safetensors'
    save_file({k:p.detach().cpu().contiguous() for k,p in params.items()},str(file))
    with torch.no_grad():
        for k,p in params.items(): p.copy_(initial[k])
        state=load_file(str(file))
        if state.keys()!=params.keys(): raise ValueError('adapter keys')
        for k,p in params.items(): p.copy_(state[k])
        if any(not torch.equal(p.cpu(),state[k]) for k,p in params.items()): raise RuntimeError('reload')
        post=float(loss(train[0]))
        if not math.isfinite(post): raise ValueError('reload loss')
    result=dict(device=device,torch=str(torch.__version__),steps=args.steps,trainable=sum(p.numel() for p in params.values()),losses=losses,delta_l2=delta,reload_first_train_loss=post,sha256=digest(file),first_id=train[0]['id'])
    if args.mode=='pilot':
        from data import paired
        @torch.inference_mode()
        def decode(r,enabled):
            for mod in modules: mod.enabled=enabled
            tokens=model.generate(**features(r),generation_config=cfg)
            return proc.batch_decode(tokens,skip_special_tokens=True)[0].strip()
        result['paired']=paired(rows,decode,args.out)
        result['manifest_sha256']=digest(args.manifest)
    result.update(peak_allocated_bytes=torch.cuda.max_memory_allocated() if device=='cuda' else None,peak_reserved_bytes=torch.cuda.max_memory_reserved() if device=='cuda' else None,seconds=time.perf_counter()-start)
    (args.out/'result.json').write_text(json.dumps(result,indent=2))
    print(result)
if __name__=='__main__': main()
