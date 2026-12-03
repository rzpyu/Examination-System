"""Download the pinned, SHA-256-verified upstream IP region databases."""
import hashlib
import json
import pathlib
import urllib.request

target = pathlib.Path(__file__).resolve().parents[1] / 'exam-server/src/main/resources/ip-region'
manifest = json.loads((target / 'manifest.json').read_text(encoding='utf-8'))
for entry in manifest['files']:
    destination = target / entry['file']
    temporary = destination.with_suffix(destination.suffix + '.download')
    with urllib.request.urlopen(entry['source'], timeout=120) as response, temporary.open('wb') as output:
        while chunk := response.read(1024 * 1024):
            output.write(chunk)
    digest = hashlib.sha256(temporary.read_bytes()).hexdigest()
    if digest != entry['sha256'] or temporary.stat().st_size != entry['bytes']:
        temporary.unlink()
        raise SystemExit('Checksum or size mismatch: ' + entry['file'])
    temporary.replace(destination)
    print(entry['file'] + ': OK')
