"""Verify the assembled app, independent of the source manifest. Use an SDK build-tools folder."""
import argparse
import hashlib
from pathlib import Path
import subprocess
import re
import sys
import zipfile

def require(cond, detail):
    if not cond:
        raise SystemExit('FAIL: ' + detail)

def sha(stream):
    h = hashlib.sha256()
    for part in iter(lambda: stream.read(1024 * 1024), b''):
        h.update(part)
    return h.hexdigest()

parser = argparse.ArgumentParser()
parser.add_argument('apk', type=Path)
parser.add_argument('build_tools', type=Path)
parser.add_argument('--test-build', action='store_true', help='allow debuggable emulator APK')
args = parser.parse_args()
here = Path(__file__).resolve().parent

def run(name, *cmd):
    ext = ('.bat' if name == 'apksigner' else '.exe') if sys.platform == 'win32' else ''
    exe = args.build_tools / (name + ext)
    return subprocess.check_output([str(exe), *map(str, cmd)], encoding='utf8', errors='replace')

cert = run('apksigner', 'verify', '--verbose', '--print-certs', args.apk)
print(next(line for line in cert.splitlines() if 'certificate SHA-256 digest' in line))
run('zipalign', '-c', '-P', 16, '4', args.apk)
print('Signature and 16 KiB APK native library alignment verified.')
badging = run('aapt', 'dump', 'badging', args.apk)
require("package: name='org.deftoffline.cs' versionCode='20'" in badging, 'package/version')
require('application-debuggable' not in badging or args.test_build, 'debug APK')
perms = set(re.findall(r"^uses-permission[^:]*: name='([^']+)'", badging, re.M))
require(perms == {'android.permission.' + p for p in (
    'FOREGROUND_SERVICE', 'FOREGROUND_SERVICE_MICROPHONE', 'RECORD_AUDIO', 'POST_NOTIFICATIONS')}, str(perms))
print('Permissions:', sorted(perms))
xml = run('aapt', 'dump', 'xmltree', args.apk, 'AndroidManifest.xml')
require('android.permission.BIND_ACCESSIBILITY_SERVICE' in xml, 'accessibility binding')
require('android.permission.INTERNET' not in xml and 'android.permission.SYSTEM_ALERT_WINDOW' not in xml, 'unexpected permission')
require(re.search(r'android:allowBackup.*0x0$', xml, re.M), 'backup not disabled')
require('E: provider ' not in xml and 'E: receiver ' not in xml, 'unexpected exported component')
with zipfile.ZipFile(args.apk) as z, zipfile.ZipFile(here / 'libs/sherpa.aar') as aar:
    names = z.namelist()
    require(len(names) == len(set(names)), 'duplicate APK entries')
    for line in (here/'src/main/assets/sha256.txt').read_text().splitlines():
        expected, name = line.split()
        if name == 'sherpa.aar':
            with (here/'libs/sherpa.aar').open('rb') as f:
                require(sha(f) == expected, 'sherpa')
        else:
            with z.open('assets/fluid/' + name) as f:
                require(sha(f) == expected, name)
    require(not any(n.endswith(('.pcm','.wav','.keystore','.jks','.pem','.jsbundle')) for n in names), 'private or test assets')
    native = {n for n in names if n.endswith('.so')}
    expected_libs = {n.replace('jni/', 'lib/', 1) for n in aar.namelist()
                     if n.endswith('.so') and n.split('/')[1] in ('arm64-v8a', 'x86_64')}
    require(native == expected_libs and any('arm64-v8a' in n for n in native), 'native libraries')
    for n in native:
        require(sha(z.open(n)) == sha(aar.open(n.replace('lib/', 'jni/', 1))), 'native code changed: ' + n)
print('Bundled model, notices and native libraries verified against release inputs.')
with args.apk.open('rb') as f:
    print('APK SHA-256', sha(f))
