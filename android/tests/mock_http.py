"""Host-only contract test. Requires a development mock on loopback. No recordings or files."""
import io, math, struct, wave, http.client, json

def request(path, body=None):
    conn = http.client.HTTPConnection('127.0.0.1', 8000, timeout=22)
    try:
        headers = {'Content-Type':'multipart/form-data; boundary=ZevQA'} if body else {}
        conn.request('POST' if body else 'GET', path, body, headers)
        r = conn.getresponse()
        data = json.loads(r.read())
        assert r.getheader('X-Request-ID')
        if path != '/healthz':
            assert data['request_id'] == r.getheader('X-Request-ID')
        return r.status, data
    finally:
        conn.close()

assert request('/healthz')[1]['status'] == 'ok'
status, ready = request('/readyz')
assert status == 200 and ready['mode'] == 'mock' and ready['components']['asr']['ready']
print('PASS healthz and readyz mock')
buf = io.BytesIO()
with wave.open(buf, 'wb') as wav:
    wav.setparams((1,2,16000,0,'NONE','NONE'))
    wav.writeframes(b''.join(struct.pack('<h',int(5000*math.sin(2*math.pi*440*i/16000))) for i in range(16000)))
for case, expected, code in [('ok',200,None),('empty_result',200,'no_speech_recognized'),
        ('stage_unavailable',200,'polish_unavailable'),('timeout',504,'timeout'),
        ('busy',503,'busy'),('not_ready',503,'engine_not_ready')]:
    data = b'--ZevQA\r\nContent-Disposition: form-data; name="audio"; filename="tone.wav"\r\nContent-Type: audio/wav\r\n\r\n'+buf.getvalue()+b'\r\n'
    for k,v in [('style','natural'),('output_language','mn'),('mock_scenario',case)]:
        data += f'--ZevQA\r\nContent-Disposition: form-data; name="{k}"\r\n\r\n{v}\r\n'.encode()
    status, result = request('/v1/transcribe', data+b'--ZevQA--\r\n')
    assert status == expected, (case, status)
    if status == 200:
        assert result['mode']=='mock' and result['audio']['sample_rate']==16000 and result['audio']['channels']==1
        assert result['style']=='natural' and result['output_language']=='mn'
        warnings = {w['code'] for w in result['warnings']}
        assert 'mock_output' in warnings
        assert bool(result['raw_text']) == (case!='empty_result')
        if code:
            assert result['final_text'] is None and code in warnings
        else:
            assert result['final_text']
    else:
        assert result['error']['code']==code
    print('PASS',case,status)
