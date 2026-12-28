"""Stands in for our server on this computer: prices, a payment page, paid at the second question, and for the email with a
new password, ours and Google's. For CoreTests.testBuying and testNewPassword.

python ios/Tests/plans_server.py 8124        No payment is made."""

import json
import sys
from http.server import BaseHTTPRequestHandler, HTTPServer

asked, letters = 0, []


class Server(BaseHTTPRequestHandler):
    def do_GET(self):
        if self.path == "/letters":
            return self.say(letters)
        new = self.headers.get("Authorization") == "Bearer new.new.new"
        usage = {"plan": "plus" if new else "free", "share": 0, "left_seconds": 900, "today_seconds": 60, "resets": "2099-01-01"}
        self.say({"google": False, "prices": {"plus": 4900, "pro": 14900}} if self.path == "/v1/config" else {"until": 1_800_000_000 if new else None, "usage": usage})

    def do_POST(self):
        global asked
        body = self.rfile.read(int(self.headers.get("Content-Length") or 0))
        if self.path == "/v1/token":
            return self.say({"id_token": "new.new.new", "refresh_token": "r", "expires_in": "3600"})
        if self.path == "/v1/checkout":
            return self.say({"id": 77, "url": "https://zev-voice.vercel.app/pay/77" if json.loads(body)["plan"] == "plus" else "https://byl.mn.evil.example/"})
        if self.path in ("/v1/reset-password", "/v1/accounts:sendOobCode"):
            letters.append([self.path, json.loads(body), self.headers.get("Authorization")])
            # Our own mail does not work for this one address.
            return self.say({}, 503 if self.path == "/v1/reset-password" and json.loads(body)["email"] == "late@x.mn" else None)
        asked += 1
        self.say({"plan": "plus" if asked > 1 else None})

    def say(self, body, status=None):
        data = json.dumps(body).encode()
        # Every request to our own server says which app and version asks; the one for a new sign-in goes to Google.
        self.send_response(status or 200 if status or self.path in ("/v1/token", "/v1/accounts:sendOobCode", "/letters") or (self.headers.get("X-Zev-App") or "").startswith("iphone/") else 400)
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)

    def log_message(self, *a):
        pass


HTTPServer(("127.0.0.1", int(sys.argv[1])), Server).serve_forever()
