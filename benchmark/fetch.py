"""Fetch public assets by pinned revision and verify local bytes."""
from pathlib import Path
import json,hashlib,subprocess,sys
root=Path(sys.argv[1])
for name,record in json.loads(Path('sources.json').read_text()).items():
    path=root/name
    if not path.exists():
        path.parent.mkdir(exist_ok=True,parents=True)
        temp=path.with_suffix(path.suffix+'.part')
        subprocess.run(['curl','-fLsS','--retry','2',record['url'],'-o',str(temp)],check=True)
    else:
        temp=path
    with temp.open('rb') as f:
        if hashlib.file_digest(f,'sha256').hexdigest()!=record['sha256']:
            raise ValueError('Checksum mismatch '+name)
    if path!=temp: temp.rename(path)
    print('verified',name)
