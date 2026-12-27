"""Loopback-only test fixture for the emulator. No credentials are checked or logged."""
import io
import os
import json
import wave
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from urllib.parse import urlsplit

cover = Path('/tmp/lynxify.png').read_bytes()
audio = io.BytesIO()
with wave.open(audio, 'wb') as wav:
    wav.setparams((1, 2, 16000, 0, 'NONE', 'NONE'))
    wav.writeframes(bytes(16000 * 2 * 90))
track = dict(id='track1', title='Playback test', artist='Local fixture', artistId='artist1', coverArt='art',albumId='album1',album='Test album')
songs = [track, dict(track, id='track2', title='Second track')]
track.update(playCount=10,genre="Rock",bpm=110)
songs += [dict(track,id=f"test{i}",title=f"Fixture {i}",playCount=i) for i in range(3,12)]
album = dict(id='album1', name='Test album', artist='Local fixture', coverArt='art')
artist = dict(id='artist1',name='Local fixture',albumCount=2,coverArt='art')
early = dict(album,id='album2', name='Early edition',year=2020,originalReleaseDate={'year':1983})
album['year']=1984
data = {
    "getTopSongs": {"topSongs":{"song":songs}},
    'getArtist': {'artist': dict(artist,album=[album,early])},
    "getPlaylist": {"playlist": {"entry": songs}},
    "getAvatar": {},
    'ping': {},
    'getAlbumList2': {'albumList2': {'album': [album,early]}},
    'getAlbum': {'album': dict(album, song=songs)},
    'search3': {'searchResult3': {'song': songs,'artist':[artist],'album':[album,early]}},
    'getStarred2': {'starred2': {'song': songs,'artist':[artist],'album':[album,early]}},
    'getPlaylists': {'playlists': {'playlist':[dict(id='pl',name='Morning drive')]}},
    'getArtists': {'artists': {'index':[{'artist':[artist]}]}},
    'getLyricsBySongId': {'lyricsList': {}},
}

class Handler(BaseHTTPRequestHandler):
    def log_message(self, *args):
        pass

    def do_GET(self):
        route = urlsplit(self.path).path.split('/')[-1].split('.')[0]
        if route in ('stream', 'download'):
            body, mime = audio.getvalue(), 'audio/wav'
        elif route == 'getCoverArt':
            body, mime = cover, 'image/png'
        else:
            payload = dict(status='ok', version='1.16.1', **data.get(route, {}))
            body = json.dumps({'subsonic-response': payload}).encode()
            mime = 'application/json'
        span = self.headers.get('Range')
        if span and mime == 'audio/wav':
            start, end = span.split('=')[1].split('-')
            first = int(start or 0)
            last = min(int(end or len(body)-1), len(body)-1)
            self.send_response(206)
            self.send_header('Content-Range', f'bytes {first}-{last}/{len(body)}')
            body = body[first:last+1]
        else:
            self.send_response(200)
        self.send_header('Content-Type', mime)
        self.send_header('Content-Length', str(len(body)))
        self.end_headers()
        self.wfile.write(body)

ThreadingHTTPServer(('127.0.0.1', int(os.getenv('MOCK_PORT', '4533'))), Handler).serve_forever()
