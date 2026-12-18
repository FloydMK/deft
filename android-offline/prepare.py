"""Retrieve only immutable release inputs. No installers or downloaded scripts."""
from pathlib import Path
from hashlib import sha256
from urllib.request import urlopen
import shutil

here = Path(__file__).resolve().parent
assets = here / 'src/main/assets'
hf = 'https://huggingface.co/FluidVoice-Labs/fluid-speech-pro-onnx/resolve/fa588e9f87f1b9ad0ca2e2d8f7eaf84dc3803581/'
aar = 'https://github.com/k2-fsa/sherpa-onnx/releases/download/v2.0.4/sherpa-onnx-2.0.4.aar'

def digest(path):
    h = sha256()
    with path.open('rb') as src:
        for block in iter(lambda: src.read(1048576), b''):
            h.update(block)
    return h.hexdigest()

for line in (assets / 'sha256.txt').read_text(encoding='ascii').splitlines():
    expected, name = line.split()
    if name != Path(name).name or '/' in name or '\\' in name:
        raise ValueError(name)
    dest = (here / 'libs' if name == 'sherpa.aar' else assets / 'fluid') / name
    dest.parent.mkdir(exist_ok=True, parents=True)
    if dest.exists() and digest(dest) == expected:
        continue
    stage = dest.with_suffix(dest.suffix + '.part')
    url = aar if name == 'sherpa.aar' else hf + name
    print('Fetching', name, flush=True)
    with urlopen(url, timeout=120) as response, stage.open('wb') as out:
        shutil.copyfileobj(response, out, length=1048576)
    if digest(stage) != expected:
        raise ValueError('Digest mismatch: ' + name)
    stage.replace(dest)
print('Verified all offline inputs.')
