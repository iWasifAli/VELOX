"""Render VELOX's short, fixed English prompts with an offline statistical voice.

The original script and rendered Ogg files use the project's Apache-2.0 license.
Only synthesized phrases are bundled. No recording, speech engine or model is
copied into the app. The build-host voice is CMU Flite 2.2's US SLT statistical
voice. See https://github.com/festvox/flite/blob/master/COPYING for the software
license. Tested with Debian libflite1 2.2-7 and FFmpeg 7.1 with flite and libvorbis.
Regenerate from the repository with python3 tools/navigation/voices.py.
"""
from pathlib import Path
import re
import subprocess

main = Path(__file__).resolve().parents[2] / "android/app/src/main"
source = main / "java/work/velox/launcher/navigation/Guidance.kt"
output = main / "res/raw"
output.mkdir(parents=True, exist_ok=True)
prompts = source.read_text(encoding="utf-8").split("enum class Prompt", 1)[1].split("}", 1)[0]
for name, phrase in re.findall(r'([A-Za-z]+)\("([A-Za-z .-]+)"\)', prompts):
    target = output / f"guide_{name.lower()}.ogg"
    subprocess.run([
        "ffmpeg", "-nostdin", "-loglevel", "error", "-f", "lavfi", "-i",
        f"flite=text='{phrase}':voice=slt", "-c:a", "libvorbis", "-ar", "16000",
        "-ac", "1", "-q:a", "3", "-map_metadata", "-1", "-flags:a", "+bitexact",
        "-fflags", "+bitexact", "-y", str(target),
    ], check=True)
    print(target.name, target.stat().st_size)
