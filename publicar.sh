#!/bin/sh
# Prepara una versión para que las apps instaladas la ofrezcan.
#   1. subir versionCode y versionName en AndroidManifest.xml
#   2. ./publicar.sh "Qué cambió"
#   3. commit y push a main
set -e
cd "$(dirname "$0")"
./build.sh
python3 - "$1" <<'P'
import glob, hashlib, json, os, re, shutil, sys
m = open('AndroidManifest.xml').read()
code = int(re.search(r'versionCode="(\d+)"', m)[1]); name = re.search(r'versionName="([^"]+)"', m)[1]
if os.path.exists('version.json') and json.load(open('version.json'))['versionCode'] >= code:
    sys.exit('Falta subir versionCode en AndroidManifest.xml')
for f in glob.glob('ControlTV-*.apk'): os.remove(f)
apk = f'ControlTV-{name}.apk'; shutil.copy('build/ControlTV.apk', apk); d = open(apk, 'rb').read()
json.dump({'versionCode': code, 'versionName': name, 'novedades': sys.argv[1], 'apk': apk,
           'size': len(d), 'sha256': hashlib.sha256(d).hexdigest()}, open('version.json', 'w'), ensure_ascii=False, indent=2)
print('Listo:', apk)
P
