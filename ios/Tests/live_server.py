"""Stands in for /v1/live on this computer: says how much sound came, then answers. For CoreTests.testLiveLine on a Mac.

python ios/Tests/live_server.py 8123        (needs `websockets`, as in requirements.txt)"""

import json
import sys

from websockets.sync.server import serve


def talk(ws):
    ask, heard = json.loads(ws.recv()), 0
    for message in ws:
        if isinstance(message, bytes):
            heard += len(message)
            ws.send(json.dumps({"partial": f"{heard}"}))
        elif json.loads(message).get("end"):
            ws.send(json.dumps({"status": 200, "raw_text": f"{heard} {ask['words']} {ws.request.headers.get('Authorization')}"}))
            return


with serve(talk, "127.0.0.1", int(sys.argv[1])) as server:
    server.serve_forever()
