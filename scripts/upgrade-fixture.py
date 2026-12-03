#!/usr/bin/env python3
"""Generated-media HTML discovery fixtures for the isolated Android upgrade check."""
import argparse
from http.server import ThreadingHTTPServer
from qa_fixture import FixtureHandler

PAGES = {
    '/html-media': '<!doctype html><title>Slasher página pública</title><audio controls><source src="/sample.wav" type="audio/wav"></audio>',
    '/og-audio': '<!doctype html><title>Slasher Open Graph</title><meta property="og:audio" content="/sample.wav">',
    '/json-audio': '<!doctype html><title>Slasher JSON-LD</title><script type="application/ld+json">{"@context":"https://schema.org","@type":"AudioObject","contentUrl":"/sample.wav"}</script>',
    '/empty-page': '<!doctype html><title>Sem mídia</title><p>Uma página pública sem recursos de áudio ou vídeo.</p>',
}

class UpgradeFixture(FixtureHandler):
    def respond(self, body):
        path = self.path.split('?', 1)[0]
        if path == '/redirect-page':
            self.send_response(302)
            self.send_header('Location', '/html-media')
            self.end_headers()
            return
        if path in PAGES:
            data = PAGES[path].encode('utf-8')
            self.send_response(200)
            self.send_header('Content-Type', 'text/html; charset=utf-8')
            self.send_header('Content-Length', str(len(data)))
            self.end_headers()
            if body:
                self.wfile.write(data)
            return
        super().respond(body)

if __name__ == '__main__':
    parser = argparse.ArgumentParser()
    parser.add_argument('--port', type=int, default=8767)
    args = parser.parse_args()
    server = ThreadingHTTPServer(('127.0.0.1', args.port), UpgradeFixture)
    print(f'Upgrade fixtures on http://127.0.0.1:{args.port}', flush=True)
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        server.server_close()
