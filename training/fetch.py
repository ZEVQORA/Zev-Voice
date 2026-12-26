"""Anonymous downloads only, with fixed revisions and checksums."""
import hashlib,json,subprocess,sys
from pathlib import Path
from experiment import public,digest

def fetch(path,url,sha,limit=None):
    if not path.exists():
        path.parent.mkdir(parents=True,exist_ok=True)
        part=path.with_suffix(path.suffix+'.part')
        args=['curl','-q','-fsSL','--proto','=https','--retry','2']
        if limit:
            with subprocess.Popen(args+['-r',f'0-{limit-1}',url],stdout=subprocess.PIPE) as proc:
                part.write_bytes(proc.stdout.read(limit))
                proc.stdout.close()
                if proc.poll() is None: proc.terminate()
        else: subprocess.run(args+[url,'-o',str(part)],check=True)
        if digest(part)!=sha: raise ValueError(str(part))
        part.replace(path)
    if digest(path)!=sha: raise ValueError(str(path))
    print('verified',path)

if __name__=='__main__':
    root=Path(sys.argv[1] if len(sys.argv)>1 else 'cache')
    for name,v in json.loads(Path('model.json').read_text()).items():
        fetch(root/name,v['url'],v['sha256'])
    url='https://huggingface.co/datasets/google/fleurs/resolve/70bb2e84b976b7e960aa89f1c648e09c59f894dd/data/mn_mn/'
    fetch(root/'train.tsv',url+'train.tsv','7121d0f3f7b6abf7b682246cdf4e22782cbba05a3d12f50c18dd023eda14af11')
    fetch(root/'prefix',url+'audio/train.tar.gz','0aaf2a07b3da39b819984b5d6942ed57f38f60e5b6dff0cb7ecf9795f7f5165b',4194304)
    print('public train sample',public(root)[0]['id'])
