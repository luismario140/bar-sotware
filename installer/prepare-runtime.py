"""Descarga el runtime Temurin para el instalador de prueba de Windows x64."""
import hashlib
import json
from pathlib import Path
import shutil
import tempfile
import urllib.request
import zipfile

root = Path(__file__).resolve().parent
destination = root / 'runtime'
if destination.exists():
    raise SystemExit('installer/runtime ya existe; consérvalo o muévelo antes de preparar otro.')
api = 'https://api.adoptium.net/v3/assets/latest/25/hotspot?architecture=x64&image_type=jre&os=windows&vendor=eclipse'
request = urllib.request.Request(api, headers={'User-Agent': 'AppBarPOS-installer-preparation'})
with urllib.request.urlopen(request, timeout=60) as response:
    assets = json.load(response)
package = assets[0]['binary']['package']
with tempfile.TemporaryDirectory(prefix='appbarpos-runtime-') as temporary:
    archive = Path(temporary) / 'runtime.zip'
    print('Descargando runtime Java para Windows...', flush=True)
    urllib.request.urlretrieve(package['link'], archive)
    with archive.open('rb') as stream:
        digest = hashlib.file_digest(stream, 'sha256').hexdigest()
    if digest.lower() != package['checksum'].lower():
        raise SystemExit('El archivo descargado no coincide con su checksum SHA-256.')
    extraction = Path(temporary) / 'extracted'
    extraction.mkdir()
    with zipfile.ZipFile(archive) as zipped:
        for info in zipped.infolist():
            target = (extraction / info.filename).resolve()
            if not target.is_relative_to(extraction.resolve()):
                raise SystemExit('El archivo contiene una ruta inválida.')
        zipped.extractall(extraction)
    entries = list(extraction.iterdir())
    if len(entries) != 1 or not (entries[0] / 'bin' / 'java.exe').is_file() or not (entries[0] / 'lib' / 'modules').is_file():
        raise SystemExit('El contenido descargado no es un runtime Java válido.')
    shutil.copytree(entries[0], destination)
print('Runtime preparado:', package['name'], flush=True)
