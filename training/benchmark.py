"""Report CER/WER and manually reviewed meaning errors from a local CSV."""
import csv
import json
import re
import sys
import unicodedata

def normalize(text):
    return ' '.join(re.findall(r'[^\W_]+', unicodedata.normalize('NFC',text).casefold(), re.UNICODE))

def distance(a,b):
    row=list(range(len(b)+1))
    for i,x in enumerate(a,1):
        new=[i]
        for j,y in enumerate(b,1):
            new.append(min(new[-1]+1,row[j]+1,row[j-1]+(x!=y)))
        row=new
    return row[-1]

def evaluate(rows):
    groups={}
    for row in rows:
        if row.get('attempted', '').strip() != '1':
            continue
        if not row['reference'].strip():
            continue
        label=row['engine'].strip() or 'unspecified'
        g=groups.setdefault(label, dict(clips=0, char_errors=0, chars=0, word_errors=0,
            words=0, reviewed=0, critical_errors=0, no_output=0))
        a,b=map(normalize,(row['reference'],row['prediction']))
        a_char,b_char=a.replace(' ',''),b.replace(' ','')
        a_words,b_words=a.split(),b.split()
        g['clips']+=1
        g['no_output']+=not bool(b)
        g['char_errors']+=distance(a_char,b_char)
        g['chars']+=len(a_char)
        g['word_errors']+=distance(a_words,b_words)
        g['words']+=len(a_words)
        vote=row.get('critical_error','').strip()
        if vote in ('0','1'):
            g['reviewed']+=1
            g['critical_errors']+=int(vote)
    for g in groups.values():
        g['cer']=g['char_errors']/g['chars'] if g['chars'] else None
        g['wer']=g['word_errors']/g['words'] if g['words'] else None
        g['critical_rate']=g['critical_errors']/g['reviewed'] if g['reviewed'] else None
    return groups

if __name__ == '__main__':
    with open(sys.argv[1], encoding='utf-8-sig', newline='') as f:
        print(json.dumps(evaluate(csv.DictReader(f)),ensure_ascii=False,indent=2))
