import unittest,tempfile,json
from pathlib import Path
import numpy as np
import soundfile as sf
from data import validate,paired,hits

class Tests(unittest.TestCase):
    def setUp(self):
        tmp=tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.root=Path(tmp.name)
        self.file=self.root/'manifest.jsonl'
        self.rows=[]
        for i,text in enumerate(['Өнөөдөр цас орлоо','Slack дээр бичээрэй','Маргааш 12 цагт уулзъя','GitHub руу ороорой']):
            x=np.zeros(16000)
            x[i*1600:i*1600+600]=.4
            x[14000:14500]=.2
            sf.write(self.root/f'{i}.wav',x,16000)
            self.rows.append(dict(id=str(i),speaker=str(i),group=str(i),text=text,wav=f'{i}.wav',
                split='train' if i<2 else 'holdout',kind='mixed' if i%2 else 'mn',
                terms=[text.split()[0]] if i%2 else [],numbers=['12'] if i==2 else [],
                consent=True,native_review=True,fresh=True))
    def load(self):
        self.file.write_text('\n'.join(map(json.dumps,self.rows)),encoding='utf8')
        return validate(self.file)
    def test_pair(self):
        d=paired(self.load(),lambda r,on:r['text'] if on else '',self.root)
        self.assertEqual(d['mixed_adapter']['terms']['exact'],1)
        self.assertEqual(d['mn_base']['wer'],1)
        self.assertEqual(hits('112 github',['12','GitHub']),0)
    def test_reject(self):
        for k,v in [('consent',False),('fresh',False),('native_review',False),('speaker','0'),('group','0'),('wav','0.wav'),('wav','../0.wav'),('numbers',[])]:
            old=self.rows[2][k]
            self.rows[2][k]=v
            with self.assertRaises(ValueError): self.load()
            self.rows[2][k]=old
    def test_text(self):
        self.rows[0]['text']=self.rows[2]['text']+'!'
        self.rows[0]['numbers']=['12']
        with self.assertRaisesRegex(ValueError,'near text'): self.load()
    def test_audio(self):
        x,sr=sf.read(self.root/'0.wav')
        sf.write(self.root/'2.wav',x*.5,sr)
        with self.assertRaisesRegex(ValueError,'near audio'): self.load()
